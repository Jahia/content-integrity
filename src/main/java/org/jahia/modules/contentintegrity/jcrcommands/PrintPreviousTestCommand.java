package org.jahia.modules.contentintegrity.jcrcommands;

import org.apache.karaf.shell.api.action.Action;
import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Reference;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.apache.karaf.shell.api.console.Session;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.jcrcommands.completers.TestDateCompleter;
import org.jahia.modules.contentintegrity.services.ContentIntegrityResults;
import org.jahia.modules.contentintegrity.services.Utils;

@Command(scope = "jcr", name = "integrity-printTestResults", description = "Reprints the result of some previous test")
@Service
public class PrintPreviousTestCommand extends JCRCommandSupport implements Action {

    @Reference
    private ContentIntegrityService integrityService;

    public static final String LAST_PRINTED_TEST = "lastPrintedTest";

    @Reference
    private Session session;

    @Argument(description = "ID of the test whose results to print. Latest test used if not defined.")
    @Completion(TestDateCompleter.class)
    private String testID;

    @Option(name = "-l", aliases = "--limit", description = "Maximum number of lines to print.")
    private String limit;

    @Option(name = "-ef", aliases = "--excludeFixedErrors", description = "Specifies if the already fixed errors have to be excluded.")
    private boolean excludeFixedErrors;

    // --dumpToCSV is kept for the scripts which use it: the reports are written in CSV and in XLSX
    @Option(name = "-d", aliases = {"--dump", "--dumpToCSV"}, description = "Dumps the errors into report files. By default, " +
            "the files are written on the filesystem in temp/content-integrity/ . The limit option is ignored when dumping.")
    private boolean dump;

    @Option(name = "-u", aliases = {"--upload"}, description = "Uploads the dump in the JCR instead of writing it on the filesystem. " +
            "This option has no effect if not combined with -d")
    private boolean uploadDump;

    @Override
    public Object execute() throws Exception {
        final ContentIntegrityResults results = loadTestResults(integrityService, testID);
        if (results == null) return null;

        session.put(LAST_PRINTED_TEST, testID);
        if (dump) {
            if (uploadDump) {
                if (!Utils.writeDumpInTheJCR(results, excludeFixedErrors, CONSOLE)) {
                    System.out.println("Failed to write the report in the JCR");
                }
            } else if (!Utils.writeDumpOnTheFilesystem(results, excludeFixedErrors)) {
                System.out.println("Failed to write the report on the filesystem");
            }
        } else {
            printContentIntegrityErrors(results, limit, !excludeFixedErrors, session);
        }
        return null;
    }
}
