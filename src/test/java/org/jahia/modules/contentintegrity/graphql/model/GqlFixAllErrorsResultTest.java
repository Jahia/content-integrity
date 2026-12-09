package org.jahia.modules.contentintegrity.graphql.model;

import org.jahia.modules.contentintegrity.api.FixAllOutcome;
import org.jahia.modules.contentintegrity.api.FixSkipReason;
import org.junit.Test;

import java.util.Map;
import java.util.stream.Collectors;

import static org.hamcrest.CoreMatchers.is;
import static org.junit.Assert.assertThat;

public class GqlFixAllErrorsResultTest {

    // The errors skipped by the fix of all the errors are counted by reason, UNREADABLE_TARGET included
    @Test
    public void countsTheSkippedErrorsByReason() {
        final FixAllOutcome outcome = new FixAllOutcome();
        outcome.addSkipped(FixSkipReason.NO_FIX);
        outcome.addSkipped(FixSkipReason.NO_FIX);
        outcome.addSkipped(FixSkipReason.UNREADABLE_TARGET);
        final GqlFixAllErrorsResult result = new GqlFixAllErrorsResult(outcome);

        assertThat(result.getSkipped(), is(3));
        final Map<String, Integer> counts = result.getSkippedReasons().stream()
                .collect(Collectors.toMap(GqlFixAllErrorsResult.GqlSkippedErrors::getReason,
                        GqlFixAllErrorsResult.GqlSkippedErrors::getCount));
        assertThat(counts.get("NO_FIX"), is(2));
        assertThat(counts.get("UNREADABLE_TARGET"), is(1));
    }

    @Test
    public void anEmptyResultSkipsNothing() {
        final GqlFixAllErrorsResult result = new GqlFixAllErrorsResult(new FixAllOutcome());
        assertThat(result.getSkipped(), is(0));
        assertThat(result.getFixed(), is(0));
        assertThat(result.getFailed(), is(0));
        assertThat(result.getFailedIds().isEmpty(), is(true));
    }
}
