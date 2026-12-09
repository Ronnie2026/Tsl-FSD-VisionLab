#include "vision_navigator.hpp"

#include <cassert>
#include <iostream>
#include <vector>

using namespace tsl::vision;

namespace {

std::vector<uint8_t> MakeUniformSignature(uint8_t base_val, uint8_t slope) {
    std::vector<uint8_t> sig(64, 0);
    for (int i = 0; i < 64; ++i) {
        sig[i] = static_cast<uint8_t>((base_val + i * slope) & 0xFF);
    }
    return sig;
}

RouteSpec BuildHomeEastRoute() {
    RouteSpec route;
    route.route_id = "home_east";
    route.route_version = "v1.0-verified";
    route.approach = "south_to_north";
    route.verified_lens = LensType::k1x;
    route.allow_garage_inherit = false;
    route.required_consecutive_frames = 2;
    route.cooldown_ms = 10000;
    route.fence = {31.2304, 121.4737, 150.0};
    route.landmarks = {
        {"home_entry", 0, MakeUniformSignature(20, 2), false, CommandType::kNone, 0},
        {"home_east_gate", 1, MakeUniformSignature(100, 1), true, CommandType::kLeftTurn, 2500}
    };
    return route;
}

RouteSpec BuildGarageRoute() {
    RouteSpec route;
    route.route_id = "company_b2_east";
    route.route_version = "v1.2-verified";
    route.approach = "garage_entry";
    route.verified_lens = LensType::k1x;
    route.allow_garage_inherit = true;
    route.garage_inherit_timeout_ms = 90000;
    route.required_consecutive_frames = 3;
    route.cooldown_ms = 10000;
    route.fence = {31.2400, 121.4800, 150.0};
    route.landmarks = {
        {"gate_entry", 0, MakeUniformSignature(10, 3), false, CommandType::kNone, 0},
        {"ramp_down", 1, MakeUniformSignature(70, 2), false, CommandType::kNone, 0},
        {"b2_a12", 2, MakeUniformSignature(150, 1), true, CommandType::kRightTurn, 2200}
    };
    return route;
}

FrameInput MakeFrame(int64_t ts,
                     const std::vector<uint8_t>& sig,
                     LensType lens,
                     bool lens_verified,
                     bool gps_valid,
                     double lat,
                     double lon) {
    FrameInput f;
    f.timestamp_ms = ts;
    f.precomputed_signature = sig;
    f.lens = lens;
    f.lens_verified = lens_verified;
    f.gps_valid = gps_valid;
    f.lat = lat;
    f.lon = lon;
    return f;
}

} // namespace

int main() {
    VisionNavigator nav;
    nav.SetRoutes({BuildHomeEastRoute(), BuildGarageRoute()});

    // TC-01: 围栏内 + 已验镜头 + 连续正向确认 -> 允许触发 LEFT_TURN
    auto d1 = nav.ProcessFrame(MakeFrame(1000, MakeUniformSignature(20, 2), LensType::k1x, true, true, 31.2304, 121.4737));
    assert(d1.command == CommandType::kNone);
    assert(d1.geo_state == GeoState::kInFence);

    auto d2 = nav.ProcessFrame(MakeFrame(1200, MakeUniformSignature(100, 1), LensType::k1x, true, true, 31.2304, 121.4737));
    assert(d2.command == CommandType::kLeftTurn);
    assert(d2.matched_frames == 2);
    assert(d2.lead_time_ms == 2500);

    // 冷却防抖锁检查（10s 内重复命中不再次触发）
    auto d2_cool = nav.ProcessFrame(MakeFrame(1500, MakeUniformSignature(100, 1), LensType::k1x, true, true, 31.2304, 121.4737));
    assert(d2_cool.command == CommandType::kNone);
    assert(d2_cool.suppress_reason == "cooldown_active");

    // TC-02: 确认公司入口后进地库 GPS 失锁 -> 继承路线并触发 RIGHT_TURN
    nav.ResetSession();
    nav.ProcessFrame(MakeFrame(10000, MakeUniformSignature(10, 3), LensType::k1x, true, true, 31.2400, 121.4800));
    nav.ProcessFrame(MakeFrame(10500, MakeUniformSignature(70, 2), LensType::k1x, true, true, 31.2400, 121.4800));
    auto d_garage = nav.ProcessFrame(MakeFrame(12000, MakeUniformSignature(150, 1), LensType::k1x, true, false, 0.0, 0.0));
    assert(d_garage.geo_state == GeoState::kGarageInherited);
    assert(d_garage.command == CommandType::kRightTurn);
    assert(d_garage.landmark_id == "b2_a12");

    // TC-03: 反方向经过同一入口（东门 -> 入口逆序） -> 拦截静默
    nav.ResetSession();
    nav.ProcessFrame(MakeFrame(20000, MakeUniformSignature(100, 1), LensType::k1x, true, true, 31.2304, 121.4737));
    auto d_rev = nav.ProcessFrame(MakeFrame(20500, MakeUniformSignature(20, 2), LensType::k1x, true, true, 31.2304, 121.4737));
    assert(d_rev.command == CommandType::kNone);
    assert(d_rev.suppress_reason == "approach_mismatch");

    // TC-04: 围栏外陌生地库相似柱号 -> 静默
    nav.ResetSession();
    auto d_out = nav.ProcessFrame(MakeFrame(30000, MakeUniformSignature(150, 1), LensType::k1x, true, true, 31.5000, 121.9000));
    assert(d_out.geo_state == GeoState::kOutOfFence);
    assert(d_out.command == CommandType::kNone);
    assert(d_out.suppress_reason == "out_of_fence");

    // TC-05: 地库未知点冷启动（GPS 不可用且无入口历史） -> 静默
    nav.ResetSession();
    auto d_cold = nav.ProcessFrame(MakeFrame(40000, MakeUniformSignature(150, 1), LensType::k1x, true, false, 0.0, 0.0));
    assert(d_cold.geo_state == GeoState::kGpsLostUnverified);
    assert(d_cold.command == CommandType::kNone);
    assert(d_cold.suppress_reason == "gps_lost_unverified");

    // TC-06: 未验证镜头（0.5x） -> 静默
    nav.ResetSession();
    auto d_lens = nav.ProcessFrame(MakeFrame(50000, MakeUniformSignature(100, 1), LensType::k0_5x, false, true, 31.2304, 121.4737));
    assert(d_lens.command == CommandType::kNone);
    assert(d_lens.suppress_reason == "lens_unverified");

    std::cout << "All vision_core TC-01..TC-06 tests passed!" << std::endl;
    return 0;
}
