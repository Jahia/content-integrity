package org.jahia.modules.contentintegrity.graphql.model;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

public class GqlScanResultsTest {

    @Test
    public void groupsTheValuesOfARepeatedColumn() {
        final Map<String, Set<String>> expected = new LinkedHashMap<>();
        expected.put("errorType", values("INVALID_VALUE_TYPE", "INVALID_VALUE_CONSTRAINT"));
        expected.put("workspace", values("default"));

        assertThat(GqlScanResults.parseFilters(Arrays.asList(
                "errorType;INVALID_VALUE_TYPE", "workspace;default", "errorType;INVALID_VALUE_CONSTRAINT"), null), is(expected));
    }

    @Test
    public void keepsARepeatedFilterOnce() {
        assertThat(GqlScanResults.parseFilters(Arrays.asList("workspace;live", "workspace;live"), null),
                is(Collections.singletonMap("workspace", values("live"))));
    }

    @Test
    public void leavesOutTheIgnoredColumns() {
        assertThat(GqlScanResults.parseFilters(Arrays.asList("errorType;A", "errorType;B", "workspace;live"), Collections.singleton("errorType")),
                is(Collections.singletonMap("workspace", values("live"))));
    }

    @Test
    public void splitsOnTheFirstSemicolonOnly() {
        assertThat(GqlScanResults.parseFilters(Collections.singleton("message;a;b"), null),
                is(Collections.singletonMap("message", values("a;b"))));
    }

    @Test
    public void ignoresAFilterWithoutValue() {
        assertThat(GqlScanResults.parseFilters(Arrays.asList("errorType", null), null), is(Collections.emptyMap()));
        assertThat(GqlScanResults.parseFilters(null, null), is(Collections.emptyMap()));
    }

    private static Set<String> values(String... values) {
        return new LinkedHashSet<>(Arrays.asList(values));
    }
}
