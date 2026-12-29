#include "core_bridge.h"
#include "../video/gl_renderer.h"
#include "../audio/audio_stream.h"
#include "../input/input_state.h"
#include <dlfcn.h>
#include <android/log.h>
#include <cstring>

#define LOG_TAG "GenieCoreBridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static void coreLogPrintf(enum retro_log_level level, const char *fmt, ...) {
    va_list va;
    va_start(va, fmt);
    int priority = ANDROID_LOG_INFO;
    switch (level) {
        case RETRO_LOG_DEBUG: priority = ANDROID_LOG_DEBUG; break;
        case RETRO_LOG_INFO:  priority = ANDROID_LOG_INFO; break;
        case RETRO_LOG_WARN:  priority = ANDROID_LOG_WARN; break;
        case RETRO_LOG_ERROR: priority = ANDROID_LOG_ERROR; break;
        default: break;
    }
    __android_log_vprint(priority, "LibretroCore", fmt, va);
    va_end(va);
}

CoreBridge::CoreBridge() = default;

void CoreBridge::setNesOverclocking(bool enabled) {
    if (mNesOverclocking.exchange(enabled) != enabled) {
        mCoreOptionsUpdated.store(true);
    }
}

void CoreBridge::setInternalResolution(bool ps1Enhanced, int pspScale) {
    int clampedPsp = (pspScale < 1) ? 1 : ((pspScale > 3) ? 3 : pspScale);
    bool changed = false;
    if (mPs1EnhancedRes.exchange(ps1Enhanced) != ps1Enhanced) changed = true;
    if (mPspResolutionScale.exchange(clampedPsp) != clampedPsp) changed = true;
    if (changed) {
        mCoreOptionsUpdated.store(true);
    }
}

CoreBridge::~CoreBridge() {
    unloadCore();
}

void CoreBridge::clearDiskCallbacksLocked() {
    mHasDiskControl = false;
    mHasDiskControlExt = false;
    memset(&mDiskControl, 0, sizeof(mDiskControl));
    memset(&mDiskControlExt, 0, sizeof(mDiskControlExt));
}

void CoreBridge::clearCoreSymbolsLocked() {
    m_retro_init = nullptr;
    m_retro_deinit = nullptr;
    m_retro_api_version = nullptr;
    m_retro_get_system_info = nullptr;
    m_retro_get_system_av_info = nullptr;
    m_retro_set_environment = nullptr;
    m_retro_set_video_refresh = nullptr;
    m_retro_set_audio_sample = nullptr;
    m_retro_set_audio_sample_batch = nullptr;
    m_retro_set_input_poll = nullptr;
    m_retro_set_input_state = nullptr;
    m_retro_set_controller_port_device = nullptr;
    m_retro_reset = nullptr;
    m_retro_run = nullptr;
    m_retro_serialize_size = nullptr;
    m_retro_serialize = nullptr;
    m_retro_unserialize = nullptr;
    m_retro_load_game = nullptr;
    m_retro_unload_game = nullptr;
    m_retro_get_memory_data = nullptr;
    m_retro_get_memory_size = nullptr;
    m_retro_cheat_reset = nullptr;
    m_retro_cheat_set = nullptr;
}

void CoreBridge::unloadGameLocked() {
    if (mGameLoaded) {
        if (m_retro_unload_game) {
            m_retro_unload_game();
        }
        mGameLoaded = false;
    }
    clearDiskCallbacksLocked();
    GLRenderer::getInstance().resetCoreState();
}

void CoreBridge::unloadCoreLocked() {
    if (mCoreHandle) {
        // 無論 retro_load_game 是否成功，dlclose 前均須清理已註冊的硬體繪圖與光碟回呼
        unloadGameLocked();
        if (mCoreInitialized && m_retro_deinit) {
            m_retro_deinit();
        }
        mCoreInitialized = false;
        clearCoreSymbolsLocked();
        mCapabilities = CoreCapabilities{};
        dlclose(mCoreHandle);
        mCoreHandle = nullptr;
    } else {
        mCoreInitialized = false;
        mGameLoaded = false;
        clearDiskCallbacksLocked();
        clearCoreSymbolsLocked();
        GLRenderer::getInstance().resetCoreState();
    }
}

bool CoreBridge::loadCore(const std::string& corePath) {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    unloadCoreLocked();

    mCoreHandle = dlopen(corePath.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!mCoreHandle) {
        LOGE("Failed to dlopen core library: %s, error: %s", corePath.c_str(), dlerror());
        return false;
    }

#define LOAD_SYM(name) \
    m_##name = reinterpret_cast<name##_t>(dlsym(mCoreHandle, #name)); \
    if (!m_##name) { \
        LOGE("Missing required symbol: %s", #name); \
        unloadCoreLocked(); \
        return false; \
    }

    LOAD_SYM(retro_init)
    LOAD_SYM(retro_deinit)
    LOAD_SYM(retro_api_version)
    LOAD_SYM(retro_get_system_info)
    LOAD_SYM(retro_get_system_av_info)
    LOAD_SYM(retro_set_environment)
    LOAD_SYM(retro_set_video_refresh)
    LOAD_SYM(retro_set_audio_sample)
    LOAD_SYM(retro_set_audio_sample_batch)
    LOAD_SYM(retro_set_input_poll)
    LOAD_SYM(retro_set_input_state)
    LOAD_SYM(retro_set_controller_port_device)
    LOAD_SYM(retro_reset)
    LOAD_SYM(retro_run)
    LOAD_SYM(retro_serialize_size)
    LOAD_SYM(retro_serialize)
    LOAD_SYM(retro_unserialize)
    LOAD_SYM(retro_load_game)
    LOAD_SYM(retro_unload_game)
    LOAD_SYM(retro_get_memory_data)
    LOAD_SYM(retro_get_memory_size)
#undef LOAD_SYM

    // 金手指為選用符號，缺少時不影響核心載入
    m_retro_cheat_reset = reinterpret_cast<retro_cheat_reset_t>(dlsym(mCoreHandle, "retro_cheat_reset"));
    m_retro_cheat_set = reinterpret_cast<retro_cheat_set_t>(dlsym(mCoreHandle, "retro_cheat_set"));

    unsigned apiVer = m_retro_api_version();
    LOGI("Libretro core loaded: %s (API v%u)", corePath.c_str(), apiVer);

    m_retro_set_environment(envCallback);
    m_retro_set_video_refresh(videoCallback);
    m_retro_set_audio_sample(audioSampleCallback);
    m_retro_set_audio_sample_batch(audioSampleBatchCallback);
    m_retro_set_input_poll(inputPollCallback);
    m_retro_set_input_state(inputStateCallback);

    m_retro_init();
    mCoreInitialized = true;

    struct retro_system_info sysInfo{};
    m_retro_get_system_info(&sysInfo);
    mCapabilities.libraryName = sysInfo.library_name ? sysInfo.library_name : "Unknown";
    mCapabilities.libraryVersion = sysInfo.library_version ? sysInfo.library_version : "0.0";
    mCapabilities.validExtensions = sysInfo.valid_extensions ? sysInfo.valid_extensions : "";
    mCapabilities.needFullPath = sysInfo.need_fullpath;

    LOGI("Core Info: name=%s, ver=%s, ext=%s, need_fullpath=%d",
         mCapabilities.libraryName.c_str(), mCapabilities.libraryVersion.c_str(),
         mCapabilities.validExtensions.c_str(), mCapabilities.needFullPath);

    return true;
}

void CoreBridge::unloadCore() {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    unloadCoreLocked();
}

bool CoreBridge::loadGame(const std::string& romPath, const std::vector<uint8_t>& romBuffer) {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (!mCoreHandle || !m_retro_load_game) return false;

    struct retro_game_info gameInfo{};
    gameInfo.path = romPath.c_str();

    if (!mCapabilities.needFullPath && !romBuffer.empty()) {
        gameInfo.data = romBuffer.data();
        gameInfo.size = romBuffer.size();
    } else {
        gameInfo.data = nullptr;
        gameInfo.size = 0;
    }

    if (!m_retro_load_game(&gameInfo)) {
        LOGE("retro_load_game failed for path: %s", romPath.c_str());
        return false;
    }

    struct retro_system_av_info avInfo{};
    m_retro_get_system_av_info(&avInfo);

    mCapabilities.fps = (avInfo.timing.fps > 0.0) ? avInfo.timing.fps : 60.0;
    mCapabilities.sampleRate = (avInfo.timing.sample_rate > 0.0) ? avInfo.timing.sample_rate : 44100.0;
    mCapabilities.baseWidth = avInfo.geometry.base_width;
    mCapabilities.baseHeight = avInfo.geometry.base_height;
    mCapabilities.aspectRatio = (avInfo.geometry.aspect_ratio > 0.0f) ? avInfo.geometry.aspect_ratio :
                                ((float)avInfo.geometry.base_width / (float)avInfo.geometry.base_height);

    GLRenderer::getInstance().setGeometry(avInfo.geometry.base_width, avInfo.geometry.base_height,
                                          avInfo.geometry.max_width, avInfo.geometry.max_height,
                                          mCapabilities.aspectRatio);
    GLRenderer::getInstance().setTargetFps(mCapabilities.fps);

    AudioRingBuffer::getInstance().init(2048, mCapabilities.sampleRate);

    mCapabilities.stateSize = m_retro_serialize_size();
    mCapabilities.supportsSaveState = (mCapabilities.stateSize > 0);

    mGameLoaded = true;
    LOGI("Game loaded successfully. FPS=%.2f, SampleRate=%.1f, StateSize=%zu",
         mCapabilities.fps, mCapabilities.sampleRate, mCapabilities.stateSize);
    return true;
}

void CoreBridge::unloadGame() {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    unloadGameLocked();
}

void CoreBridge::runFrame() {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (mGameLoaded && m_retro_run) {
        m_retro_run();
    }
}

void CoreBridge::reset() {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (mGameLoaded && m_retro_reset) {
        m_retro_reset();
    }
}

bool CoreBridge::serializeState(std::vector<uint8_t>& outBuffer) {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (!mGameLoaded || !m_retro_serialize || !m_retro_serialize_size) return false;
    size_t size = m_retro_serialize_size();
    if (size == 0) return false;

    outBuffer.resize(size);
    bool ok = m_retro_serialize(outBuffer.data(), size);
    if (!ok) {
        outBuffer.clear();
        LOGE("retro_serialize failed");
    }
    return ok;
}

bool CoreBridge::unserializeState(const std::vector<uint8_t>& inBuffer) {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (!mGameLoaded || !m_retro_unserialize || inBuffer.empty()) return false;
    return m_retro_unserialize(inBuffer.data(), inBuffer.size());
}

bool CoreBridge::getSramData(std::vector<uint8_t>& outSram) {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (!mGameLoaded || !m_retro_get_memory_data || !m_retro_get_memory_size) return false;
    size_t size = m_retro_get_memory_size(RETRO_MEMORY_SAVE_RAM);
    void* data = m_retro_get_memory_data(RETRO_MEMORY_SAVE_RAM);
    if (size == 0 || !data) return false;

    outSram.resize(size);
    memcpy(outSram.data(), data, size);
    return true;
}

bool CoreBridge::setSramData(const std::vector<uint8_t>& inSram) {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (!mGameLoaded || !m_retro_get_memory_data || !m_retro_get_memory_size) return false;
    size_t size = m_retro_get_memory_size(RETRO_MEMORY_SAVE_RAM);
    void* data = m_retro_get_memory_data(RETRO_MEMORY_SAVE_RAM);
    if (size == 0 || !data || inSram.size() > size) return false;

    memcpy(data, inSram.data(), inSram.size());
    return true;
}

void CoreBridge::resetCheats() {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (mGameLoaded && m_retro_cheat_reset) {
        m_retro_cheat_reset();
    }
}

bool CoreBridge::setCheat(unsigned index, bool enabled, const std::string& code) {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (!mGameLoaded || !m_retro_cheat_set || code.empty()) return false;
    m_retro_cheat_set(index, enabled, code.c_str());
    return true;
}

bool CoreBridge::envCallback(unsigned cmd, void* data) {
    auto& cb = CoreBridge::getInstance();
    switch (cmd) {
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
            if (!data) return false;
            auto fmt = *static_cast<const enum retro_pixel_format*>(data);
            if (fmt == RETRO_PIXEL_FORMAT_RGB565 ||
                fmt == RETRO_PIXEL_FORMAT_XRGB8888 ||
                fmt == RETRO_PIXEL_FORMAT_0RGB1555) {
                GLRenderer::getInstance().setPixelFormat(fmt);
                return true;
            }
            return false;
        }
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY: {
            if (!data) return false;
            *static_cast<const char**>(data) = cb.mSystemDir.c_str();
            return true;
        }
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY: {
            if (!data) return false;
            *static_cast<const char**>(data) = cb.mSaveDir.c_str();
            return true;
        }
        case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY: {
            if (!data) return false;
            *static_cast<const char**>(data) = cb.mCoreAssetsDir.c_str();
            return true;
        }
        case RETRO_ENVIRONMENT_GET_CAN_DUPE: {
            if (!data) return false;
            *static_cast<bool*>(data) = true;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE: {
            if (!data) return false;
            auto* cbStruct = static_cast<struct retro_log_callback*>(data);
            cbStruct->log = coreLogPrintf;
            return true;
        }
        case RETRO_ENVIRONMENT_SET_HW_RENDER: {
            if (!data) return false;
            auto* hw = static_cast<struct retro_hw_render_callback*>(data);
            hw->get_current_framebuffer = []() -> uintptr_t {
                return GLRenderer::getInstance().getCurrentFramebuffer();
            };
            hw->get_proc_address = (retro_hw_get_proc_address_t)eglGetProcAddress;
            GLRenderer::getInstance().setHwRenderCallback(*hw);
            return true;
        }
        case RETRO_ENVIRONMENT_SET_GEOMETRY: {
            if (!data) return false;
            auto* geom = static_cast<const struct retro_game_geometry*>(data);
            GLRenderer::getInstance().setGeometry(geom->base_width, geom->base_height,
                                                  geom->max_width, geom->max_height,
                                                  geom->aspect_ratio);
            return true;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            if (!data) return false;
            auto* var = static_cast<struct retro_variable*>(data);
            if (!var->key) return false;

            // 支援各平台核心之四人 Multitap / Four Score 擴充選項
            if (strcmp(var->key, "pcsx_rearmed_multitap") == 0) {
                var->value = "port 1";
                return true;
            }
            if (strcmp(var->key, "snes9x_multitap") == 0) {
                var->value = "port 2";
                return true;
            }
            if (strcmp(var->key, "fceumm_fourscore") == 0) {
                var->value = "enabled";
                return true;
            }
            if (strcmp(var->key, "fceumm_overclocking") == 0) {
                var->value = cb.mNesOverclocking.load() ? "2x-Postrender" : "disabled";
                return true;
            }
            if (strcmp(var->key, "pcsx_rearmed_neon_enhancement_enable") == 0) {
                var->value = cb.mPs1EnhancedRes.load() ? "enabled" : "disabled";
                return true;
            }
            if (strcmp(var->key, "ppsspp_internal_resolution") == 0) {
                switch (cb.mPspResolutionScale.load()) {
                    case 3: var->value = "1440x816"; break;
                    case 2: var->value = "960x544"; break;
                    default: var->value = "480x272"; break;
                }
                return true;
            }
            return false;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE: {
            if (!data) return false;
            *static_cast<bool*>(data) = cb.mCoreOptionsUpdated.exchange(false);
            return true;
        }
        case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
        case RETRO_ENVIRONMENT_SET_VARIABLES:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL: {
            return true;
        }
        case RETRO_ENVIRONMENT_SET_DISK_CONTROL_INTERFACE: {
            if (!data) return false;
            cb.mDiskControl = *static_cast<const struct retro_disk_control_callback*>(data);
            cb.mHasDiskControl = true;
            LOGI("Core registered disk control interface");
            return true;
        }
        case RETRO_ENVIRONMENT_SET_DISK_CONTROL_EXT_INTERFACE: {
            if (!data) return false;
            cb.mDiskControlExt = *static_cast<const struct retro_disk_control_ext_callback*>(data);
            cb.mHasDiskControlExt = true;
            LOGI("Core registered disk control ext interface");
            return true;
        }
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS: {
            if (!data) return false;
            *static_cast<bool*>(data) = true;
            return true;
        }
        default:
            return false;
    }
}

void CoreBridge::videoCallback(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (!data) return;
    if (data == RETRO_HW_FRAME_BUFFER_VALID) {
        // 硬體渲染核心通知影格就緒，絕不送入 CPU 軟體像素 memcpy 迴圈
        GLRenderer::getInstance().notifyHwFrameReady(width, height);
        return;
    }
    GLRenderer::getInstance().updateSoftwareFrame(data, width, height, pitch);
}

void CoreBridge::audioSampleCallback(int16_t left, int16_t right) {
    AudioRingBuffer::getInstance().writeStereoSamples(left, right);
}

size_t CoreBridge::audioSampleBatchCallback(const int16_t* data, size_t frames) {
    return AudioRingBuffer::getInstance().writeBatch(data, frames);
}

void CoreBridge::inputPollCallback() {
    InputManagerNative::getInstance().pollInputs();
}

int16_t CoreBridge::inputStateCallback(unsigned port, unsigned device, unsigned index, unsigned id) {
    return InputManagerNative::getInstance().getInputState(port, device, index, id);
}

bool CoreBridge::setControllerPortDevice(unsigned port, unsigned device) {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (!mCoreHandle || !m_retro_set_controller_port_device) return false;
    m_retro_set_controller_port_device(port, device);
    return true;
}

bool CoreBridge::setDiskIndex(unsigned index) {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (!mCoreHandle || !mGameLoaded) return false;

    auto switchDisk = [&](auto getNumImages, auto setEjectState, auto setImageIndex, const char* label) -> bool {
        if (getNumImages) {
            unsigned total = getNumImages();
            if (index >= total) return false;
        }
        if (!setImageIndex) return false;
        if (setEjectState && !setEjectState(true)) {
            LOGW("Disk eject failed via %s interface", label);
            return false;
        }
        bool switched = setImageIndex(index);
        bool inserted = setEjectState ? setEjectState(false) : true;
        bool ok = switched && inserted;
        LOGI("Disk switched via %s interface to index %u (switched=%d, inserted=%d)",
             label, index, switched, inserted);
        return ok;
    };

    if (mHasDiskControlExt) {
        return switchDisk(mDiskControlExt.get_num_images, mDiskControlExt.set_eject_state,
                          mDiskControlExt.set_image_index, "Ext");
    }
    if (mHasDiskControl) {
        return switchDisk(mDiskControl.get_num_images, mDiskControl.set_eject_state,
                          mDiskControl.set_image_index, "Standard");
    }
    LOGW("setDiskIndex called but core did not register disk control interface");
    return false;
}

unsigned CoreBridge::getDiskCount() const {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (!mCoreHandle || !mGameLoaded) return 0;
    if (mHasDiskControlExt && mDiskControlExt.get_num_images) {
        return mDiskControlExt.get_num_images();
    }
    if (mHasDiskControl && mDiskControl.get_num_images) {
        return mDiskControl.get_num_images();
    }
    return 0;
}

int CoreBridge::getCurrentDiskIndex() const {
    std::lock_guard<std::mutex> lock(mSessionMutex);
    if (!mCoreHandle || !mGameLoaded) return -1;
    if (mHasDiskControlExt && mDiskControlExt.get_image_index) {
        return static_cast<int>(mDiskControlExt.get_image_index());
    }
    if (mHasDiskControl && mDiskControl.get_image_index) {
        return static_cast<int>(mDiskControl.get_image_index());
    }
    return -1;
}
