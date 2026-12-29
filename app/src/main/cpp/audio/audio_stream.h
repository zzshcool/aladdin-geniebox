#ifndef AUDIO_STREAM_H__
#define AUDIO_STREAM_H__

#include <stdint.h>
#include <stddef.h>
#include <vector>
#include <mutex>
#include <condition_variable>
#include <chrono>
#include <atomic>
#include <algorithm>

class AudioRingBuffer {
public:
    static AudioRingBuffer& getInstance() {
        static AudioRingBuffer instance;
        return instance;
    }

    void init(size_t capacityFrames, double sampleRate) {
        {
            std::lock_guard<std::mutex> lock(mMutex);
            mCapacitySamples = capacityFrames * 2; // stereo
            mBuffer.resize(mCapacitySamples, 0);
            mHead = 0;
            mTail = 0;
            mAvailableSamples = 0;
            mHasProduced = false;
            mInUnderrun = false;
            mStopRequested = false;
            mSampleRate.store(sampleRate, std::memory_order_relaxed);
            mUnderrunCount.store(0, std::memory_order_relaxed);
            mOverflowCount.store(0, std::memory_order_relaxed);
        }
        mCv.notify_all();
    }

    void wakeAll() {
        {
            std::lock_guard<std::mutex> lock(mMutex);
            mStopRequested = true;
        }
        mCv.notify_all();
    }

    void writeStereoSamples(int16_t left, int16_t right) {
        {
            std::lock_guard<std::mutex> lock(mMutex);
            if (mCapacitySamples == 0) return;

            if (mAvailableSamples + 2 > mCapacitySamples) {
                // Buffer overflow: drop oldest samples
                mTail = (mTail + 2) % mCapacitySamples;
                mAvailableSamples -= 2;
                mOverflowCount.fetch_add(1, std::memory_order_relaxed);
            }

            mBuffer[mHead] = left;
            mBuffer[(mHead + 1) % mCapacitySamples] = right;
            mHead = (mHead + 2) % mCapacitySamples;
            mAvailableSamples += 2;
            mHasProduced = true;
            mInUnderrun = false;
        }
        mCv.notify_one();
    }

    size_t writeBatch(const int16_t* data, size_t frames) {
        if (!data || frames == 0) return 0;
        {
            std::lock_guard<std::mutex> lock(mMutex);
            if (mCapacitySamples == 0) return 0;

            size_t samplesToWrite = frames * 2;
            for (size_t i = 0; i < samplesToWrite; i += 2) {
                if (mAvailableSamples + 2 > mCapacitySamples) {
                    mTail = (mTail + 2) % mCapacitySamples;
                    mAvailableSamples -= 2;
                    mOverflowCount.fetch_add(1, std::memory_order_relaxed);
                }
                mBuffer[mHead] = data[i];
                mBuffer[(mHead + 1) % mCapacitySamples] = data[i + 1];
                mHead = (mHead + 2) % mCapacitySamples;
                mAvailableSamples += 2;
            }
            mHasProduced = true;
            mInUnderrun = false;
        }
        mCv.notify_one();
        return frames;
    }

    size_t read(int16_t* outData, size_t maxSamples) {
        if (!outData || maxSamples == 0) return 0;
        std::unique_lock<std::mutex> lock(mMutex);
        if (mAvailableSamples == 0) {
            if (mStopRequested) return 0;
            mCv.wait_for(lock, std::chrono::milliseconds(5), [this] {
                return mAvailableSamples > 0 || mStopRequested;
            });
            if (mAvailableSamples == 0) {
                if (mHasProduced && !mInUnderrun && !mStopRequested) {
                    mUnderrunCount.fetch_add(1, std::memory_order_relaxed);
                    mInUnderrun = true;
                }
                return 0;
            }
        }

        size_t samplesToRead = std::min(maxSamples, mAvailableSamples);
        for (size_t i = 0; i < samplesToRead; ++i) {
            outData[i] = mBuffer[mTail];
            mTail = (mTail + 1) % mCapacitySamples;
        }
        mAvailableSamples -= samplesToRead;
        return samplesToRead;
    }

    double getSampleRate() const { return mSampleRate.load(std::memory_order_relaxed); }
    size_t getUnderruns() const { return mUnderrunCount.load(std::memory_order_relaxed); }
    size_t getOverflows() const { return mOverflowCount.load(std::memory_order_relaxed); }

private:
    AudioRingBuffer() : mCapacitySamples(0), mHead(0), mTail(0), mAvailableSamples(0) {}
    std::mutex mMutex;
    std::condition_variable mCv;
    std::vector<int16_t> mBuffer;
    size_t mCapacitySamples;
    size_t mHead;
    size_t mTail;
    size_t mAvailableSamples;
    bool mHasProduced = false;
    bool mInUnderrun = false;
    bool mStopRequested = false;
    std::atomic<double> mSampleRate{44100.0};
    std::atomic<size_t> mUnderrunCount{0};
    std::atomic<size_t> mOverflowCount{0};
};

#endif
