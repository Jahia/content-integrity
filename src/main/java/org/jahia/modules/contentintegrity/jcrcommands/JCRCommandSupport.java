package org.jahia.modules.contentintegrity.jcrcommands;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang.math.NumberUtils;
import org.apache.karaf.shell.api.console.Session;
import org.apache.karaf.shell.api.console.Terminal;
import org.apache.karaf.shell.support.table.Col;
import org.apache.karaf.shell.support.table.Row;
import org.apache.karaf.shell.support.table.ShellTable;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.ExternalLogger;
import org.jahia.modules.contentintegrity.services.ContentIntegrityResults;

import java.util.List;

// TODO : this is a fork from org.jahia.bundles.jcrcommands , which doesn't export a required package
public class JCRCommandSupport {

    // The keys of the session where jcr:cd and jcr:workspace store the current path and workspace
    private static final String WORKSPACE = "JcrCommand.WORKSPACE";
    private static final String PATH = "JcrCommand.PATH";
    protected static final ExternalLogger CONSOLE = System.out::println;
    private static final int DEFAULT_LIMIT = 20;

    protected String getCurrentPath(Session session) {
        return StringUtils.defaultString((String) session.get(PATH), "/");
    }

    protected String getCurrentWorkspace(Session session) {
        return StringUtils.defaultString((String) session.get(WORKSPACE), "default");
    }

    /**
     * Loads the results of a scan, or of the latest scan if no ID is specified, and prints a message if they can't be found
     */
    protected ContentIntegrityResults loadTestResults(ContentIntegrityService service, String testID) {
        final ContentIntegrityResults results = service.getTestResults(testID);
        if (results == null) {
            if (StringUtils.isBlank(testID)) System.out.println("No previous test results found");
            else System.out.println(String.format("No test results found for the ID %s", testID));
        }
        return results;
    }

    /**
     * Returns the error at the specified index of the errors, or prints a message and returns null if there is none
     */
    protected ContentIntegrityError getError(List<ContentIntegrityError> errors, String errorID) {
        final int errorIdx = NumberUtils.toInt(errorID, -1);
        if (errorIdx < 0 || errorIdx >= errors.size()) {
            System.out.println(String.format("The specified error (id=%s) couldn't be found", errorID));
            return null;
        }
        return errors.get(errorIdx);
    }

    protected void printContentIntegrityErrors(ContentIntegrityResults results, String limitStr, Session session) {
        printContentIntegrityErrors(results, limitStr, true, session);
    }

    protected void printContentIntegrityErrors(ContentIntegrityResults results, String limitStr, boolean printFixedErrors, Session session) {
        if (results == null) {
            System.out.println("An error occurred while testing the content integrity");
            return;
        }
        System.out.println(String.format("Content integrity tested in %s", results.getFormattedTestDuration()));
        final List<ContentIntegrityError> errors = results.getErrors();
        if (CollectionUtils.isEmpty(errors)) {
            // An interrupted scan has not checked all the content: finding no error proves nothing
            if (!results.isInterrupted()) System.out.println("No error found");
            return;
        }
        final Terminal term = session.getTerminal();
        final int termWidth = term != null ? term.getWidth() : 180;
        final ShellTable table = new ShellTable().size(termWidth - 1);
        table.column(new Col("ID"));
        table.column(new Col("Fixed").alignCenter());
        table.column(new Col("Error"));
        table.column(new Col("Workspace").alignCenter());
        table.column(new Col("UUID"));
        table.column(new Col("Node type"));
        table.column(new Col("Locale").alignCenter());
        table.column(new Col("Message").wrap());

        int errorID = 0;
        int nbPrintedErrors = 0;
        final int limit = NumberUtils.toInt(limitStr, DEFAULT_LIMIT);
        for (ContentIntegrityError error : errors) {
            if (nbPrintedErrors >= limit) break;
            final boolean fixed = error.isFixed();
            if (printFixedErrors || !fixed) {
                nbPrintedErrors++;
                final Row row = table.addRow();
                row.addContent(errorID,
                        fixed ? "X" : "",
                        StringUtils.defaultString(error.getIntegrityCheckName()),
                        StringUtils.defaultString(error.getWorkspace()),
                        StringUtils.defaultString(error.getUuid()),
                        StringUtils.defaultString(error.getPrimaryType()),
                        StringUtils.defaultString(error.getLocale()),
                        StringUtils.defaultString(error.getConstraintMessage()));
            }
            errorID++;
        }
        table.print(System.out, true);
        final int errorsCount = errors.size();
        if (errorsCount > errorID)
            System.out.println(String.format("Printed the first %s errors. Total number of errors: %s", nbPrintedErrors, errorsCount));
    }
}
