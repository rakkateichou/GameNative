// Tests for lsfg::LsfgPacer: a simulated game presents frames at a fixed rate, the render loop plans once per game
// frame, and the test counts the frames sent to the panel (game frames + generated ones) per second.
#include "../lsfg_pacer.hpp"

#include <chrono>
#include <cstdio>

namespace {

int g_fail = 0;
int g_pass = 0;

#define CHECK(cond, ...)                                                    \
    do {                                                                    \
        if (cond) {                                                         \
            ++g_pass;                                                       \
        } else {                                                            \
            ++g_fail;                                                       \
            std::fprintf(stderr, "FAIL %s:%d: %s: ", __FILE__, __LINE__, #cond); \
            std::fprintf(stderr, __VA_ARGS__);                              \
            std::fputc('\n', stderr);                                       \
        }                                                                   \
    } while (0)

constexpr size_t CAPACITY = 3;  // swapchain images the renderer can spare, as on the Thor

// Frames shown per second over [settle, settle + seconds) for a game at source_fps.
double OutputRate(lsfg::LsfgPacerConfig config, double source_fps, double settle = 2.0,
                  double seconds = 10.0) {
    lsfg::LsfgPacer pacer;
    pacer.SetConfig(config);
    const auto start = lsfg::LsfgPacer::Clock::time_point{} + std::chrono::hours(1);
    uint64_t frames = 0;
    double shown = 0;
    for (double t = 0; t < settle + seconds; t += 1.0 / source_fps) {
        ++frames;
        const auto now = start + std::chrono::duration_cast<lsfg::LsfgPacer::Clock::duration>(
                                     std::chrono::duration<double>(t));
        const lsfg::LsfgPlan plan = pacer.Plan(CAPACITY, frames, now);
        if (t >= settle) shown += 1.0 + static_cast<double>(plan.generations);
    }
    return shown / seconds;
}

lsfg::LsfgPacerConfig Multiplier(uint32_t multiplier, float refresh) {
    lsfg::LsfgPacerConfig config;
    config.multiplier = multiplier;
    config.target_rate = 0;
    config.refresh_rate = refresh;
    return config;
}

lsfg::LsfgPacerConfig Target(uint32_t target, float refresh) {
    lsfg::LsfgPacerConfig config;
    config.multiplier = 2;
    config.target_rate = target;
    config.refresh_rate = refresh;
    return config;
}

void TestMultiplierFitsPanel() {
    // 25 fps x2 = 50 fps fits a 60 Hz panel: every game frame gets its generated frame.
    const double rate = OutputRate(Multiplier(2, 60), 25);
    CHECK(rate > 49.0 && rate < 51.0, "x2 at 25 fps on 60 Hz shows %.1f fps, want 50", rate);
    // 40 fps x2 on a 120 Hz panel: 80 fps, fits.
    const double fast_panel = OutputRate(Multiplier(2, 120), 40);
    CHECK(fast_panel > 79.0 && fast_panel < 81.0, "x2 at 40 fps on 120 Hz shows %.1f fps, want 80",
          fast_panel);
}

void TestMultiplierCappedAtRefreshRate() {
    // Skyrim on the Thor: 35 fps x2 = 70 fps on a 60 Hz panel. Frames past 60 per second can't be shown: they queue
    // up (the renderer blocks in dequeueBuffer, holding back the game's frames) and are dropped.
    const double rate = OutputRate(Multiplier(2, 60), 35);
    CHECK(rate <= 61.0 && rate >= 57.0, "x2 at 35 fps on 60 Hz shows %.1f fps, want about 60", rate);
    // x3 at 25 fps = 75 fps on 60 Hz: also capped.
    const double x3 = OutputRate(Multiplier(3, 60), 25);
    CHECK(x3 <= 61.0 && x3 >= 57.0, "x3 at 25 fps on 60 Hz shows %.1f fps, want about 60", x3);
}

void TestNoGenerationAtRefreshRate() {
    // A game already at the refresh rate leaves no room for generated frames.
    const double rate = OutputRate(Multiplier(2, 60), 60);
    CHECK(rate <= 61.0, "x2 at 60 fps on 60 Hz shows %.1f fps, want 60", rate);
}

void TestUnknownRefreshRateKeepsMultiplier() {
    // Without a refresh rate there is nothing to cap at: the multiplier applies as before.
    const double rate = OutputRate(Multiplier(2, 0), 35);
    CHECK(rate > 69.0 && rate < 71.0, "x2 at 35 fps, refresh unknown, shows %.1f fps, want 70", rate);
}

void TestTargetRateUnchanged() {
    const double rate = OutputRate(Target(50, 60), 25);
    CHECK(rate > 48.0 && rate < 52.0, "target 50 at 25 fps shows %.1f fps, want 50", rate);
    const double capped = OutputRate(Target(90, 60), 35);
    CHECK(capped <= 61.0 && capped >= 57.0, "target 90 on 60 Hz at 35 fps shows %.1f fps, want 60", capped);
}

}  // namespace

int main() {
    TestMultiplierFitsPanel();
    TestMultiplierCappedAtRefreshRate();
    TestNoGenerationAtRefreshRate();
    TestUnknownRefreshRateKeepsMultiplier();
    TestTargetRateUnchanged();
    std::printf("lsfg pacer: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
