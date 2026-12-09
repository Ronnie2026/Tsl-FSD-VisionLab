#include "vision_navigator.hpp"

#include <algorithm>
#include <cmath>
#include <limits>

namespace tsl::vision {

namespace {
constexpr double kEarthRadiusMeters = 6371000.0;
constexpr double kPi = 3.14159265358979323846;
constexpr float kMinMatchSimilarity = 0.78f;

double DegToRad(double deg) {
    return deg * kPi / 180.0;
}
} // namespace

double HaversineDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
    const double d_lat = DegToRad(lat2 - lat1);
    const double d_lon = DegToRad(lon2 - lon1);
    const double a = std::sin(d_lat / 2.0) * std::sin(d_lat / 2.0) +
                     std::cos(DegToRad(lat1)) * std::cos(DegToRad(lat2)) *
                     std::sin(d_lon / 2.0) * std::sin(d_lon / 2.0);
    const double c = 2.0 * std::atan2(std::sqrt(a), std::sqrt(1.0 - a));
    return kEarthRadiusMeters * c;
}

std::vector<uint8_t> ComputeSignature8x8(const uint8_t* gray_data, int width, int height, int stride) {
    if (!gray_data || width <= 0 || height <= 0 || stride < width) {
        return {};
    }
    std::vector<uint8_t> sig(64, 0);
    const int cell_w = std::max(1, width / 8);
    const int cell_h = std::max(1, height / 8);
    for (int gy = 0; gy < 8; ++gy) {
        const int y_start = gy * cell_h;
        const int y_end = (gy == 7) ? height : std::min(height, (gy + 1) * cell_h);
        for (int gx = 0; gx < 8; ++gx) {
            const int x_start = gx * cell_w;
            const int x_end = (gx == 7) ? width : std::min(width, (gx + 1) * cell_w);
            uint64_t sum = 0;
            uint64_t count = 0;
            for (int y = y_start; y < y_end; ++y) {
                const uint8_t* row = gray_data + y * stride;
                for (int x = x_start; x < x_end; ++x) {
                    sum += row[x];
                    ++count;
                }
            }
            sig[gy * 8 + gx] = count > 0 ? static_cast<uint8_t>(sum / count) : 0;
        }
    }
    return sig;
}

float SignatureSimilarity(const std::vector<uint8_t>& a, const std::vector<uint8_t>& b) {
    if (a.empty() || a.size() != b.size()) {
        return 0.0f;
    }
    double sum_abs_diff = 0.0;
    for (size_t i = 0; i < a.size(); ++i) {
        sum_abs_diff += std::abs(static_cast<int>(a[i]) - static_cast<int>(b[i]));
    }
    const double mean_diff = sum_abs_diff / static_cast<double>(a.size());
    const double sim = 1.0 - (mean_diff / 255.0);
    return static_cast<float>(std::max(0.0, std::min(1.0, sim)));
}

void VisionNavigator::SetRoutes(std::vector<RouteSpec> routes) {
    routes_ = std::move(routes);
    ResetSession();
}

void VisionNavigator::ClearRoutes() {
    routes_.clear();
    ResetSession();
}

void VisionNavigator::ResetSession() {
    state_ = ActiveRouteState{};
}

const RouteSpec* VisionNavigator::FindMatchingFenceRoute(double lat, double lon, LensType lens) const {
    const RouteSpec* best_route = nullptr;
    double best_dist = std::numeric_limits<double>::max();
    for (const auto& route : routes_) {
        if (route.verified_lens != lens) {
            continue;
        }
        const double dist = HaversineDistanceMeters(lat, lon, route.fence.center_lat, route.fence.center_lon);
        if (dist <= route.fence.radius_meters && dist < best_dist) {
            best_dist = dist;
            best_route = &route;
        }
    }
    return best_route;
}

const RouteSpec* VisionNavigator::FindRouteById(const std::string& route_id) const {
    for (const auto& route : routes_) {
        if (route.route_id == route_id) {
            return &route;
        }
    }
    return nullptr;
}

DecisionOutput VisionNavigator::ProcessFrame(const FrameInput& frame) {
    DecisionOutput out;

    // 1. 镜头未验证直接拦截（TC-06）
    if (!frame.lens_verified || frame.lens == LensType::kUnknown) {
        out.geo_state = frame.gps_valid ? GeoState::kOutOfFence : GeoState::kGpsLostUnverified;
        out.suppress_reason = "lens_unverified";
        return out;
    }

    const RouteSpec* active_route = nullptr;

    // 2. 地理围栏判定与地库失锁继承（TC-02, TC-04, TC-05）
    if (frame.gps_valid) {
        active_route = FindMatchingFenceRoute(frame.lat, frame.lon, frame.lens);
        if (!active_route) {
            state_.entry_confirmed = false;
            state_.garage_inherited = false;
            state_.gps_lost_since_ms = -1;
            state_.route_id.clear();
            state_.last_sequence_index = -1;
            state_.forward_streak = 0;
            state_.reverse_streak = 0;
            out.geo_state = GeoState::kOutOfFence;
            out.suppress_reason = "out_of_fence";
            return out;
        }

        if (state_.route_id != active_route->route_id) {
            state_ = ActiveRouteState{};
            state_.route_id = active_route->route_id;
        }
        state_.garage_inherited = false;
        state_.gps_lost_since_ms = -1;
        out.geo_state = GeoState::kInFence;
    } else {
        // GPS 不可用：仅当之前在地面围栏已确认入口且允许进库继承时才续接
        const RouteSpec* prev_route = FindRouteById(state_.route_id);
        if (!prev_route || !state_.entry_confirmed || !prev_route->allow_garage_inherit ||
            prev_route->verified_lens != frame.lens) {
            out.geo_state = GeoState::kGpsLostUnverified;
            out.suppress_reason = "gps_lost_unverified";
            return out;
        }

        if (state_.gps_lost_since_ms < 0) {
            state_.gps_lost_since_ms = frame.timestamp_ms;
        }
        if ((frame.timestamp_ms - state_.gps_lost_since_ms) > prev_route->garage_inherit_timeout_ms) {
            ResetSession();
            out.geo_state = GeoState::kGpsLostUnverified;
            out.suppress_reason = "garage_inherit_timeout";
            return out;
        }

        active_route = prev_route;
        state_.garage_inherited = true;
        out.geo_state = GeoState::kGarageInherited;
    }

    out.route_id = active_route->route_id;
    out.route_version = active_route->route_version;
    out.approach = active_route->approach;

    // 3. 提取或读取当前帧紧凑视觉签名
    std::vector<uint8_t> sig = frame.precomputed_signature;
    if (sig.empty() && frame.gray_data != nullptr) {
        sig = ComputeSignature8x8(frame.gray_data, frame.width, frame.height, frame.stride);
    }
    if (sig.empty()) {
        out.suppress_reason = "empty_frame";
        return out;
    }

    // 4. 在当前激活路线中匹配最佳地标
    const LandmarkSpec* best_lm = nullptr;
    float best_sim = 0.0f;
    for (const auto& lm : active_route->landmarks) {
        const float sim = SignatureSimilarity(sig, lm.signature);
        if (sim > best_sim) {
            best_sim = sim;
            best_lm = &lm;
        }
    }

    if (!best_lm || best_sim < kMinMatchSimilarity) {
        out.confidence = best_sim;
        out.suppress_reason = "no_landmark_match";
        return out;
    }

    out.confidence = best_sim;
    out.landmark_id = best_lm->id;

    // 5. 序列一致性 & 正反向校验（TC-03）
    if (state_.last_sequence_index < 0) {
        state_.last_sequence_index = best_lm->sequence_index;
        state_.forward_streak = 1;
        state_.reverse_streak = 0;
        if (best_lm->sequence_index == 0) {
            state_.entry_confirmed = true;
        }
    } else if (best_lm->sequence_index > state_.last_sequence_index) {
        // 严格正向递增（入口 -> 地标）
        state_.last_sequence_index = best_lm->sequence_index;
        state_.forward_streak += 1;
        state_.reverse_streak = 0;
        if (state_.forward_streak >= 2) {
            state_.entry_confirmed = true;
        }
    } else if (best_lm->sequence_index == state_.last_sequence_index) {
        // 同一地标连续帧稳定命中
        state_.forward_streak += 1;
    } else {
        // 序列逆序（如 东门 -> 入口），判定为反方向经过
        state_.last_sequence_index = best_lm->sequence_index;
        state_.reverse_streak += 1;
        state_.forward_streak = 0;
        state_.entry_confirmed = false;
        out.suppress_reason = "approach_mismatch";
        return out;
    }

    if (state_.reverse_streak > 0) {
        out.suppress_reason = "approach_mismatch";
        return out;
    }

    out.matched_frames = state_.forward_streak;

    // 6. 连续帧阈值 & 触发点校验（TC-01, TC-02）
    if (!best_lm->is_trigger_point || best_lm->trigger_command == CommandType::kNone) {
        out.suppress_reason = "non_trigger_landmark";
        return out;
    }

    if (state_.forward_streak < active_route->required_consecutive_frames) {
        out.suppress_reason = "insufficient_consecutive_frames";
        return out;
    }

    if ((frame.timestamp_ms - state_.last_trigger_ms) < active_route->cooldown_ms) {
        out.suppress_reason = "cooldown_active";
        return out;
    }

    state_.last_trigger_ms = frame.timestamp_ms;
    out.command = best_lm->trigger_command;
    out.lead_time_ms = best_lm->lead_time_ms;
    out.suppress_reason.clear();
    return out;
}

} // namespace tsl::vision
