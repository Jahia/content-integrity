package org.jahia.modules.contentintegrity.services;

import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

public class ScanResultsFiltersTest {

    @Test
    public void groupsTheValuesOfARepeatedColumn() {
        final Map<String, Set<String>> expected = new LinkedHashMap<>();
        expected.put("errorType", values("INVALID_VALUE_TYPE", "INVALID_VALUE_CONSTRAINT"));
        expected.put("workspace", values("default"));

        assertThat(ScanResultsDetailsImpl.parseFilters(Arrays.asList(
                "errorType;INVALID_VALUE_TYPE", "workspace;default", "errorType;INVALID_VALUE_CONSTRAINT"), null), is(expected));
    }

    @Test
    public void keepsARepeatedFilterOnce() {
        assertThat(ScanResultsDetailsImpl.parseFilters(Arrays.asList("workspace;live", "workspace;live"), null),
                is(Collections.singletonMap("workspace", values("live"))));
    }

    @Test
    public void leavesOutTheIgnoredColumns() {
        assertThat(ScanResultsDetailsImpl.parseFilters(Arrays.asList("errorType;A", "errorType;B", "workspace;live"), Collections.singleton("errorType")),
                is(Collections.singletonMap("workspace", values("live"))));
    }

    @Test
    public void splitsOnTheFirstSemicolonOnly() {
        assertThat(ScanResultsDetailsImpl.parseFilters(Collections.singleton("message;a;b"), null),
                is(Collections.singletonMap("message", values("a;b"))));
    }

    @Test
    public void keepsTheEmptyValue() {
        assertThat(ScanResultsDetailsImpl.parseFilters(Arrays.asList("locale;", "locale;en"), null),
                is(Collections.singletonMap("locale", values("", "en"))));
    }

    @Test
    public void readsAMissingValueAsTheEmptyValue() {
        final ContentIntegrityError error = ContentIntegrityErrorImpl.restoreError("error-1", "/sites/mySite/home", "uuid", "jnt:page", null,
                "default", null, new ContentIntegrityErrorTypeImpl("BROKEN_REF"), "Broken reference", "ReferencesSanityCheck",
                "ReferencesSanityCheck", Collections.emptyMap(), Collections.emptySet(), false);

        assertThat(ScanResultsDetailsImpl.columnValue(error, "locale"), is(""));
        assertThat(ScanResultsDetailsImpl.columnValue(error, "workspace"), is("default"));
    }

    @Test
    public void ignoresAFilterWithoutValue() {
        assertThat(ScanResultsDetailsImpl.parseFilters(Arrays.asList("errorType", ";value", null), null), is(Collections.emptyMap()));
        assertThat(ScanResultsDetailsImpl.parseFilters(null, null), is(Collections.emptyMap()));
    }

    private static Set<String> values(String... values) {
        return new LinkedHashSet<>(Arrays.asList(values));
    }
}
