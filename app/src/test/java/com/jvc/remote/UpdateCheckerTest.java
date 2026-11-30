package com.jvc.remote;

import org.junit.Test;

import static org.junit.Assert.*;

/** Update metadata parsing and the comparison semantics the updater depends on. */
public class UpdateCheckerTest {

    @Test
    public void parseExtractsAllFields() throws Exception {
        String json = "{\"version_code\": 6, \"version_name\": \"1.5.0\","
                + " \"download_url\": \"https://example.com/app.apk\", \"notes\": \"stuff\"}";
        UpdateChecker.Info info = UpdateChecker.parse(json);
        assertEquals(6, info.versionCode);
        assertEquals("1.5.0", info.versionName);
        assertEquals("https://example.com/app.apk", info.downloadUrl);
        assertEquals("stuff", info.notes);
    }

    @Test
    public void parseToleratesMissingOptionalFields() throws Exception {
        UpdateChecker.Info info = UpdateChecker.parse("{\"version_code\": 4}");
        assertEquals(4, info.versionCode);
        assertEquals(UpdateChecker.APK_FALLBACK_URL, info.downloadUrl);
        assertEquals("", info.versionName);
        assertEquals("", info.notes);
    }

    @Test
    public void parseRejectsMissingOrBadVersionCode() {
        try {
            UpdateChecker.parse("{\"version_name\": \"9.9.9\"}");
            fail("expected JSONException");
        } catch (org.json.JSONException expected) { }
        try {
            UpdateChecker.parse("{\"version_code\": -3}");
            fail("expected JSONException");
        } catch (org.json.JSONException expected) { }
        try {
            UpdateChecker.parse("not json at all");
            fail("expected JSONException");
        } catch (org.json.JSONException expected) { }
    }

    @Test
    public void decideSemantics() {
        assertEquals(UpdateChecker.STATUS_AVAILABLE, UpdateChecker.decide(5, 4));
        assertEquals(UpdateChecker.STATUS_UP_TO_DATE, UpdateChecker.decide(4, 4));
        assertEquals(UpdateChecker.STATUS_UP_TO_DATE, UpdateChecker.decide(3, 4));
    }
}
