package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jsyntaxpane.util.StringUtils;
import org.junit.jupiter.api.Test;

public class StringUtilsTest {
    @Test
    public void camelCaseMatchesPrefixesAndHumps() {
        assertTrue(StringUtils.camelCaseMatch("getContentType", "get"));
        assertTrue(StringUtils.camelCaseMatch("getContentType", "gCT"));
        assertTrue(StringUtils.camelCaseMatch("getContentType", "gC"));
        assertFalse(StringUtils.camelCaseMatch("getContentType", "gTC"));
        assertFalse(StringUtils.camelCaseMatch("getContentType", "xyz"));
        assertFalse(StringUtils.camelCaseMatch("", "a"));
        assertFalse(StringUtils.camelCaseMatch("get", "gCT"));
    }
}
