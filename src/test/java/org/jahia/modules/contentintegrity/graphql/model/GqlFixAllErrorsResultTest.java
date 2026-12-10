package org.jahia.modules.contentintegrity.graphql.model;

import org.junit.Test;

import java.util.Map;
import java.util.stream.Collectors;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.junit.Assert.assertThat;

public class GqlFixAllErrorsResultTest {

    // The errors skipped by the fix of all the errors are counted by reason, UNREADABLE_TARGET included
    @Test
    public void countsTheSkippedErrorsByReason() {
        final GqlFixAllErrorsResult result = new GqlFixAllErrorsResult();

        result.addSkipped(GqlFixAllErrorsResult.SkipReason.NO_FIX);
        result.addSkipped(GqlFixAllErrorsResult.SkipReason.NO_FIX);
        result.addSkipped(GqlFixAllErrorsResult.SkipReason.UNREADABLE_TARGET);

        assertThat(result.getSkipped(), is(3));
        final Map<String, Integer> counts = result.getSkippedReasons().stream()
                .collect(Collectors.toMap(GqlFixAllErrorsResult.GqlSkippedErrors::getReason,
                        GqlFixAllErrorsResult.GqlSkippedErrors::getCount));
        assertThat(counts.get("NO_FIX"), is(2));
        assertThat(counts.get("UNREADABLE_TARGET"), is(1));
    }

    @Test
    public void anEmptyResultSkipsNothing() {
        final GqlFixAllErrorsResult result = new GqlFixAllErrorsResult();
        assertThat(result.getSkipped(), is(0));
        assertThat(result.getFixed(), is(0));
        assertThat(result.getFailed(), is(0));
        assertThat(result.getFailedIds().isEmpty(), is(true));
    }
}
