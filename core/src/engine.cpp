#include "resonare/engine.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

Engine::Engine(double sampleRate, std::size_t channels)
    : sampleRate_(sampleRate), channels_(std::min(channels, kMaxChannels)) {}

void Engine::setPreampDb(double db) {
    preampGain_ = static_cast<float>(std::pow(10.0, db / 20.0));
}

void Engine::setBands(const BiquadParams* bands, std::size_t count) {
    bandCount_ = (bands == nullptr) ? 0 : std::min(count, kMaxBands);
    for (std::size_t b = 0; b < bandCount_; ++b) bands_[b] = bands[b];
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        for (std::size_t b = 0; b < bandCount_; ++b) {
            filters_[ch][b].configure(bands_[b], sampleRate_);
        }
    }
}

void Engine::process(float* interleaved, std::size_t frames) {
    if (!enabled_ || interleaved == nullptr) return;
    const std::size_t nBands = bandCount_;
    for (std::size_t i = 0; i < frames; ++i) {
        float* frame = interleaved + i * channels_;
        for (std::size_t ch = 0; ch < channels_; ++ch) {
            float s = frame[ch] * preampGain_;
            for (std::size_t b = 0; b < nBands; ++b) {
                s = filters_[ch][b].process(s);
            }
            frame[ch] = s;
        }
    }
}

void Engine::reset() {
    for (auto& channel : filters_) {
        for (auto& f : channel) f.reset();
    }
}

}  // namespace resonare
