package org.jahia.modules.contentintegrity.api;

/**
 * Thrown by a fix on results whose errors are being fixed by a fix of all the errors: both would change the same errors.
 */
public class FixAllRunningException extends IllegalStateException {

    public FixAllRunningException(String resultsID) {
        super("The errors of the results " + resultsID + " are being fixed by a fix of all the errors: wait until it is over");
    }
}
