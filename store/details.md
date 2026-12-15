## The administration page

The module adds a page to the administration, under **Server > System > Content Integrity**. The page displays the scan which runs, if any, and the results of the stored scans. Use **New scan** to run a scan.

![Content Integrity page](ui-overview.png)

The permissions that control the page, the fixes and the deletions are described in the Installation tab. The same service is available in the Karaf console: see the Commands tab.

## Run a scan

**New scan** opens a dialog to configure the scan. The dialog keeps the selection and the parameters from one scan to the next.

![New scan dialog](ui-new-scan.png)

### The checks

All the available checks, provided by the module itself or by extensions, are listed. Those configured as active are preselected. Use **Select all** and **Unselect all** to change the selection quickly.

Each check has a help button that opens its documentation. A configurable check also has a configure button, which opens a dialog to edit its parameters. The dialog can also reset them to their default values.

### The scope

- **Root node.** The scan is executed on a tree, by default on the whole JCR, starting from its root node. To scan a single site, a specific section or the files hierarchy of a site, specify the related root node as the root of the scan.
- **Excluded subtrees.** All the nodes under the specified one are scanned, unless some subtrees are specified to be excluded. If needed, add the path of the root nodes of the trees to skip. Click on a path to remove it from the list.
- **Workspace.** The scan can be run on a single workspace, or on both.
- **Virtual nodes.** Virtual nodes (for example exposed by an EDP connector) can be excluded from the scan. This is useful when processing those nodes involves a lot of connections to a 3rd party system, with an important impact on the duration of the scan.

## Follow the scan

While a scan runs, a card displays it above the results, with its start date and its logs. **Stop** interrupts it at the end of its current step. The scan is run in background, and leaving the page has no impact on its execution: when coming back to the page, the running scan is displayed again.

The page opens, and reopens once reloaded, without any results selected: choose a scan in **Scan** to display its results. When a scan launched from the page is over, its results are displayed.

Each scan of the results tells its status, finished, interrupted or failed, and keeps its log, displayed with **Show the logs**. The errors of a scan which did not finish are not displayed, since they do not cover the whole tree.

## Explore the results

Select the scan to display, by its date and its workspace, and choose the columns to display. The path, the workspace, the check name, the error type and the message are displayed by default.

### Filters

The filters are always displayed. They filter the errors on the workspace, the check, the error type, the site, the node type, the locale, the message, the impact on the XML import or the fix status. Each filter value shows its number of errors.

By default, only the errors which make the XML import fail are displayed. **Clear the filters** displays all of them.

### Errors grouped by node

The errors are grouped by node. The errors of a node which has several of them follow a row which tells its path and its workspace, and whose chevron hides or shows them. Click on the path or the UUID of a node to open it in the JCR browser of the `tools` area.

### The side panel

A click on the row of an error, or Enter on it, opens the errors of its node in a side panel. The panel shows the node, then each of its errors with all its information, including the extra information provided by the check. A click on another row displays the errors of its node in the same panel, and Escape closes it.

![Errors of a node](ui-error-details.png)

The panel tells when the node has been removed since the scan, for example by the fix of another error.

## Fix the errors

> [!CAUTION]
> Fixing the errors changes the JCR, and can't be undone. A fix writes to the repository with a system session, whatever the permissions on the node. Depending on the error, it deletes nodes and their subtree, properties or access control entries, changes values, or publishes content. Back up the repository before fixing errors in production, read what each fix does in the [documentation of the checks](https://github.com/Jahia/content-integrity/blob/feat/store-data/docs/embedded-tests.md#summary), and narrow the filters to the errors to fix before using **Fix all** or `jcr:integrity-fix *`.

The fixes are offered to the users who hold `adminContentIntegrityFix`. Every fix is run once confirmed, after the box **Be careful, data are going to be altered in this environment** is ticked.

### Fix all the errors that match the filters

**Fix all** runs the fix of every error matching the filters, then displays how many errors were fixed, not fixed, skipped and already fixed. Each error fixed or not fixed is tagged as such in its row.

These errors are skipped:

- the errors whose check provides no fix,
- the errors fixed with a chosen or typed value,
- the errors whose node does not exist anymore.

Some fixes remove content, so narrow the filters to the errors to fix first.

### Fix the errors of a node

In the side panel, **Fix** runs the fix of the check which has detected the error, when the check provides one. **Fix all**, in the panel, fixes together the errors of the node which can be fixed now. The confirmation applies to every fix of the panel, from its buttons or from Enter in the field of a value.

An error fixed with a value has the field of the value in the panel, and **Fix** sends it:

- a missing mandatory property,
- a value which breaks the constraints of its definition, chosen among the accepted values,
- a missing template, chosen among the templates available to the page,
- the missing roles of an access control entry, chosen among the roles which can be given at its place.

The errors of a virtual node, served by an external provider such as a mount point, are not fixed from the panel.

The outcome of a fix, **Fixed** or **Not fixed**, stays displayed in the first column of the row.

## Results and reports

### Where they are stored

The results are stored in the JCR, under `/sites/systemsite/files/content-integrity-reports`, from the start of their scan. They remain available after a restart. The CSV and XLSX reports of a scan are uploaded in the same folder, and can be downloaded from the page.

A report describes the whole scanned repository, so the reports folder is readable by the server administrators only. The role `privileged`, which every editor of every site holds on the system site, is denied on it.

### Retention

The reports older than 30 days are deleted by a background job. The job is configured by `org.jahia.modules.contentintegrity.reports`, with `retentionDays` (0 to keep them all) and `cleanupIntervalHours`.

The CSV and XLSX reports uploaded in this folder by a version 3.x of the module are kept after an upgrade, readable by the server administrators only. They are neither listed nor deleted by this job: delete them by hand once they are no longer needed.

### Delete the results

The deletions are offered to the users who hold `adminContentIntegrityDelete`.

- **Delete**, next to the reports, deletes the results of the selected scan, after a confirmation: its errors, its log, and its CSV and XLSX reports. It is offered for the scans which are not running. The page then displays no results until a scan is chosen, as after **Refresh**.
- **Delete all**, in the menu after the title **Scan results**, deletes the results of all the scans, except the ones of a running scan. Its confirmation is enabled once the box **Be careful, data are going to be altered in this environment** is ticked. The page then displays **No scan results yet**.

The content is not changed, and the errors not fixed are detected again by the next scan.

## More documentation

- [Embedded tests](https://github.com/Jahia/content-integrity/blob/feat/store-data/docs/embedded-tests.md#summary): the checks of the module, their errors and their fixes.
- [How to extend it](https://github.com/Jahia/content-integrity/blob/feat/store-data/docs/how-to-extend.md#summary)
- [Groovy scripts](https://github.com/Jahia/content-integrity/blob/feat/store-data/docs/groovy-scripts.md#summary)
- [Release notes](https://github.com/Jahia/content-integrity/blob/feat/store-data/docs/release-notes.md#summary)
- [Cypress tests](https://github.com/Jahia/content-integrity/blob/feat/store-data/tests/README.md)
