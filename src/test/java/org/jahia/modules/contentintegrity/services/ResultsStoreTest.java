package org.jahia.modules.contentintegrity.services;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.hamcrest.CoreMatchers.is;
import static org.junit.Assert.assertThat;

public class ResultsStoreTest {

    // The skipped errors are stored as "REASON:identifier": the format survives an identifier which holds a colon
    @Test
    public void writesAndReadsBackTheSkippedErrorsByReason() {
        final Map<String, Set<String>> skippedErrors = new HashMap<>();
        skippedErrors.put("TAKES_VALUES", new HashSet<>(Arrays.asList("error-1", "error-2")));
        skippedErrors.put("NODE_NOT_FOUND", new HashSet<>(Collections.singletonList("error:with:colons")));

        assertThat(ResultsStore.parseSkippedErrorIds(ResultsStore.toSkippedErrorValues(skippedErrors)), is(skippedErrors));
    }

    // A stored value without the reason of the skip is ignored, instead of corrupting the read of the others
    @Test
    public void ignoresAMalformedStoredValue() {
        assertThat(ResultsStore.parseSkippedErrorIds(new String[]{"TAKES_VALUES:error-1", "", ":", "malformed"}),
                is(Collections.singletonMap("TAKES_VALUES", Collections.singleton("error-1"))));
        assertThat(ResultsStore.parseSkippedErrorIds(new String[]{"malformed"}).isEmpty(), is(true));
    }
}
