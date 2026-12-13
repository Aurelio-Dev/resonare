#pragma once

#include <cstddef>

namespace resonare {

// Valor com rampa linear por amostra. Usado em todo parâmetro que precisa
// mudar sem estalo (ganhos, liga/desliga, teto do limitador...).
struct Ramp {
    double current = 0.0, target = 0.0, step = 0.0;
    std::size_t remaining = 0;

    void snap(double v) {
        current = target = v;
        remaining = 0;
    }
    void moveTo(double v, std::size_t samples) {
        target = v;
        if (samples == 0 || v == current) {
            snap(v);
            return;
        }
        step = (v - current) / static_cast<double>(samples);
        remaining = samples;
    }
    bool moving() const { return remaining > 0; }
    double next() {
        if (remaining > 0) {
            current += step;
            if (--remaining == 0) current = target;
        }
        return current;
    }
};

}  // namespace resonare

namespace resonare {

// Como Ramp, mas com curva em S (smoothstep): começa e termina com inclinação
// zero. Para mudanças grandes de ganho, o "canto" de uma rampa linear já se
// ouve como um clique fraco; a curva em S tira esse canto.
struct SCurve {
    double from = 0.0, target = 0.0, current = 0.0;
    std::size_t pos = 0, len = 0;

    void snap(double v) {
        from = target = current = v;
        pos = len = 0;
    }
    void moveTo(double v, std::size_t samples) {
        if (samples == 0 || v == current) {
            snap(v);
            return;
        }
        from = current;
        target = v;
        pos = 0;
        len = samples;
    }
    bool moving() const { return pos < len; }
    double next() {
        if (pos < len) {
            const double t = static_cast<double>(++pos) / static_cast<double>(len);
            current = pos == len ? target : from + (target - from) * (t * t * (3.0 - 2.0 * t));
        }
        return current;
    }
};

}  // namespace resonare
