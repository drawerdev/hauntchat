package io.github.drawerdev.aichat.onboarding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class OpenRouterAuthTest {
    @Test
    public void authUrlHasCallbackChallengeStateAndLabel() {
        String u = OpenRouterAuth.buildAuthUrl(5555, "CHAL", "ST_1");
        assertTrue(u.startsWith("https://openrouter.ai/auth?"));
        assertTrue(u.contains("callback_url=http%3A%2F%2Flocalhost%3A5555%2Fcallback"));
        assertTrue(u.contains("code_challenge=CHAL"));
        assertTrue(u.contains("code_challenge_method=S256"));
        assertTrue(u.contains("state=ST_1"));
        assertTrue(u.contains("key_label=HauntChat"));
    }

    @Test
    public void headlessUrlHasNoCallbackOrState() {
        String u = OpenRouterAuth.buildHeadlessAuthUrl("CHAL");
        assertTrue(u.contains("code_challenge=CHAL"));
        assertTrue(u.contains("code_challenge_method=S256"));
        assertTrue(u.contains("key_label=HauntChat"));
        assertFalse(u.contains("callback_url"));
        assertFalse(u.contains("state="));
    }

    @Test
    public void exchangeBodyIsEscapedJson() throws Exception {
        JSONObject o = new JSONObject(OpenRouterAuth.buildExchangeBody("a\"b\\c", "ver"));
        assertEquals("a\"b\\c", o.getString("code"));
        assertEquals("ver", o.getString("code_verifier"));
        assertEquals("S256", o.getString("code_challenge_method"));
    }

    @Test
    public void parseKey() {
        assertEquals("sk-or-x", OpenRouterAuth.parseKey("{\"key\":\"sk-or-x\"}"));
        assertNull(OpenRouterAuth.parseKey("{\"key\":\"\"}"));
        assertNull(OpenRouterAuth.parseKey("{}"));
        assertNull(OpenRouterAuth.parseKey("not json"));
        assertNull(OpenRouterAuth.parseKey(null));
    }

    @Test
    public void normalizePastedCode() {
        assertEquals("abc", OpenRouterAuth.normalizePastedCode("  abc \n"));
        assertEquals("abc", OpenRouterAuth.normalizePastedCode(" \"abc\" "));
        assertEquals("abc", OpenRouterAuth.normalizePastedCode("'abc'"));
        assertNull(OpenRouterAuth.normalizePastedCode("   "));
        assertNull(OpenRouterAuth.normalizePastedCode("\"\""));
        assertNull(OpenRouterAuth.normalizePastedCode(null));
    }

    @Test
    public void errorReasonParsing() {
        assertEquals("Invalid code", OpenRouterAuth.errorReason(
                "{\"error\":{\"message\":\"Invalid code\",\"code\":400}}", "abc", "ver"));
        assertEquals("line one line two end", OpenRouterAuth.errorReason(
                "{\"error\":{\"message\":\"  line one\\r\\n\\tline   two\\nend \"}}", "abc", "ver"));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append('x');
        }
        String r = OpenRouterAuth.errorReason("{\"error\":{\"message\":\"" + sb + "\"}}", "abc", "ver");
        assertEquals(80, r.length());
        assertTrue(r.endsWith("\u2026"));
        assertNull(OpenRouterAuth.errorReason("{\"error\":{\"message\":\"bad abc here\"}}", "abc", "ver"));
        assertNull(OpenRouterAuth.errorReason("{\"error\":{\"message\":\"bad ver here\"}}", "abc", "ver"));
        assertNull(OpenRouterAuth.errorReason("not json", "abc", "ver"));
        assertNull(OpenRouterAuth.errorReason("{\"foo\":1}", "abc", "ver"));
        assertNull(OpenRouterAuth.errorReason("{\"error\":\"x\"}", "abc", "ver"));
        assertNull(OpenRouterAuth.errorReason("{\"error\":{\"message\":\"   \"}}", "abc", "ver"));
        assertNull(OpenRouterAuth.errorReason("{\"error\":{}}", "abc", "ver"));
        assertNull(OpenRouterAuth.errorReason(null, "abc", "ver"));
    }

    @Test
    public void failureDetailText() {
        assertEquals("HTTP 400: Invalid code", OpenRouterAuth.failureDetail(400, "Invalid code"));
        assertEquals("HTTP 400", OpenRouterAuth.failureDetail(400, null));
        assertEquals("HTTP 400", OpenRouterAuth.failureDetail(400, "  "));
        assertNull(OpenRouterAuth.failureDetail(0, "x"));
    }
}
