package org.jahia.modules.contentintegrity.services;

import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.junit.Assert.assertThat;

public class ContentIntegrityErrorImplTest {

    // The transitions of the outcome of a fix: an error fixed by a later fix is neither failed, nor skipped anymore
    @Test
    public void aFixedErrorIsNeitherFailedNorSkippedAnymore() {
        final ContentIntegrityError error = restoreError();
        error.setFixFailed(true);
        error.setFixSkipReason("TAKES_VALUES");

        error.setFixed(true);

        assertThat(error.isFixed(), is(true));
        assertThat(error.isFixFailed(), is(false));
        assertThat(error.getFixSkipReason(), nullValue());
    }

    @Test
    public void aSkippedErrorCarriesItsReasonUntilItIsFixed() {
        final ContentIntegrityError error = restoreError();
        assertThat(error.getFixSkipReason(), nullValue());

        error.setFixSkipReason("UNREADABLE_TARGET");

        assertThat(error.getFixSkipReason(), is("UNREADABLE_TARGET"));
    }

    // The transitions of the outcome of a fix: a skipped error whose fix runs and fails is not
    // skipped anymore, its failure is the outcome to tell
    @Test
    public void aSkippedErrorIsNotSkippedAnymoreOnceItsFixFails() {
        final ContentIntegrityError error = restoreError();
        error.setFixSkipReason("TAKES_VALUES");

        error.setFixFailed(true);

        assertThat(error.isFixFailed(), is(true));
        assertThat(error.getFixSkipReason(), nullValue());
    }

    private static ContentIntegrityError restoreError() {
        final Map<String, Object> extraInfos = new HashMap<>();
        return ContentIntegrityErrorImpl.restoreError("error-1", "/sites/mySite/home", "uuid", "jnt:page", null, "default", null,
                new ContentIntegrityErrorTypeImpl("BROKEN_REF"), "Broken reference", "ReferencesSanityCheck",
                "ReferencesSanityCheck", extraInfos, Collections.emptySet(), false);
    }
}
