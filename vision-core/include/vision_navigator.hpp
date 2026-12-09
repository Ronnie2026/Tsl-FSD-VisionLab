#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace tsl::vision {

enum class LensType { kUnknown, k1x, k0_5x };
enum class CommandType { kNone, kLeftTurn, kRightTurn, kStraight, kCancel };
enum class GeoState { kOutOfFence, kInFence, kGarageInherited, kGpsLostUnverified };

struct GeoFence {
    double center_lat = 0.0;
    double center_lon = 0.0;
    double radius_meters = 120.0;
};

struct LandmarkSpec {
    std::string id;
    int sequence_index = 0;
    std::vector<uint8_t> signature;  // 8x8 compact visual signature (64 dims)
    bool is_trigger_point = false;
    CommandType trigger_command = CommandType::kNone;
    int lead_time_ms = 2500;
};

struct RouteSpec {
    std::string route_id;
    std::string route_version;
    std::string approach;
    LensType verified_lens = LensType::k1x;
    bool allow_garage_inherit = false;
    int64_t garage_inherit_timeout_ms = 90000;
    int required_consecutive_frames = 3;
    int64_t cooldown_ms = 10000;
    GeoFence fence;
    std::vector<LandmarkSpec> landmarks;
};

struct FrameInput {
    int64_t timestamp_ms = 0;
    int width = 0;
    int height = 0;
    const uint8_t* gray_data = nullptr;
    int stride = 0;
    std::vector<uint8_t> precomputed_signature;  // Optional 64-byte signature when gray_data is null
    LensType lens = LensType::kUnknown;
    bool lens_verified = false;
    bool gps_valid = false;
    double lat = 0.0;
    double lon = 0.0;
    float gps_accuracy_m = 0.0f;
};

struct DecisionOutput {
    CommandType command = CommandType::kNone;
    GeoState geo_state = GeoState::kOutOfFence;
    float confidence = 0.0f;
    int matched_frames = 0;
    int lead_time_ms = 0;
    std::string route_id;
    std::string route_version;
    std::string approach;
    std::string landmark_id;
    std::string suppress_reason;
};

double HaversineDistanceMeters(double lat1, double lon1, double lat2, double lon2);

std::vector<uint8_t> ComputeSignature8x8(const uint8_t* gray_data, int width, int height, int stride);

float SignatureSimilarity(const std::vector<uint8_t>& a, const std::vector<uint8_t>& b);

class VisionNavigator {
public:
    void SetRoutes(std::vector<RouteSpec> routes);
    void ClearRoutes();
    DecisionOutput ProcessFrame(const FrameInput& frame);
    void ResetSession();

private:
    struct ActiveRouteState {
        std::string route_id;
        bool entry_confirmed = false;
        bool garage_inherited = false;
        int64_t gps_lost_since_ms = -1;
        int last_sequence_index = -1;
        int forward_streak = 0;
        int reverse_streak = 0;
        int64_t last_trigger_ms = -1000000;
    };

    std::vector<RouteSpec> routes_;
    ActiveRouteState state_;

    const RouteSpec* FindMatchingFenceRoute(double lat, double lon, LensType lens) const;
    const RouteSpec* FindRouteById(const std::string& route_id) const;
};

} // namespace tsl::vision
