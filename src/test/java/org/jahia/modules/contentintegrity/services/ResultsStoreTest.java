package org.jahia.modules.contentintegrity.services;

import org.jahia.modules.contentintegrity.api.FixSkipReason;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.hamcrest.CoreMatchers.is;
import static org.junit.Assert.assertThat;

public class ResultsStoreTest {

    // The skipped errors are stored as "REASON:identifier": the format survives an identifier which holds a colon
    @Test
    public void writesAndReadsBackTheSkippedErrorsByReason() {
        final Map<FixSkipReason, Set<String>> skippedErrors = new EnumMap<>(FixSkipReason.class);
        skippedErrors.put(FixSkipReason.TAKES_VALUES, new HashSet<>(Arrays.asList("error-1", "error-2")));
        skippedErrors.put(FixSkipReason.NODE_NOT_FOUND, new HashSet<>(Collections.singletonList("error:with:colons")));

        assertThat(ResultsStore.parseSkippedErrorIds(ResultsStore.toSkippedErrorValues(skippedErrors)), is(skippedErrors));
    }

    // A stored value without the reason of the skip, or with a reason no version of the module knows, is ignored,
    // instead of corrupting the read of the others
    @Test
    public void ignoresAMalformedStoredValue() {
        assertThat(ResultsStore.parseSkippedErrorIds(new String[]{"TAKES_VALUES:error-1", "", ":", "malformed"}),
                is(Collections.singletonMap(FixSkipReason.TAKES_VALUES, Collections.singleton("error-1"))));
        assertThat(ResultsStore.parseSkippedErrorIds(new String[]{"malformed"}).isEmpty(), is(true));
        assertThat(ResultsStore.parseSkippedErrorIds(new String[]{"FOO:error-1", "UNREADABLE_TARGET:error-2"}),
                is(Collections.singletonMap(FixSkipReason.UNREADABLE_TARGET, Collections.singleton("error-2"))));
    }
}
