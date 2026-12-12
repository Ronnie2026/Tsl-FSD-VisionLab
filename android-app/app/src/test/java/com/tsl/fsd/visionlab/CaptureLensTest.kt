package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.recorder.DatasetCapture
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptureLensTest {
    private val manifest = JSONObject("""{"schema_version":1,"video_file":"video.mp4"}""")

    @Test fun legacyFallbackRequiresConfirmedMainOnlyDevice() {
        assertNull(DatasetCapture.captureLensFromManifest(manifest, false))
        assertEquals(LensType.LENS_1X, DatasetCapture.captureLensFromManifest(manifest, true))
        assertNull(DatasetCapture.captureLensFromManifest(JSONObject(), true))
    }

    @Test fun explicitLensAlwaysWins() {
        for (lens in LensType.values()) {
            manifest.put("capture_lens", lens.wireName)
            assertEquals(lens, DatasetCapture.captureLensFromManifest(manifest, true))
            assertEquals(lens, DatasetCapture.captureLensFromManifest(manifest, false))
        }
    }

    @Test fun unknownMetadataIsNotTreatedAsLegacy() {
        manifest.put("capture_lens", "unknown")
        assertNull(DatasetCapture.captureLensFromManifest(manifest, true))
    }
}
