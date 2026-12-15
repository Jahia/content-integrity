Content Integrity is a Jahia module that provides an extensible service to test the integrity of the content. It scans the JCR, reports the errors it finds, and can fix some of them. It is made for the server administrators.

![Content Integrity page](ui-overview.png)

## Main features

- An administration page, under **Server > System > Content Integrity**, to run a scan, follow it and explore its results.
- A scan of the whole JCR or of one tree, on one workspace or on both, with subtrees to exclude.
- A list of checks to select for each scan. Some checks have parameters to configure. Extensions can add their own checks.
- Results stored in the JCR, with CSV and XLSX reports to download.
- Filters on the errors, and a side panel with the details of the errors of a node.
- A fix for the errors whose check provides one, error by error or for all the errors that match the filters.
- The same service in the Karaf console, with the `jcr:integrity-*` commands.
- Three permissions to separate the scans, the fixes and the deletion of the results.

![Errors of a node](ui-error-details.png)

## Requirements

- Jahia 8.1.5.0 or later.
- The modules `default`, `graphql-dxm-provider` and `serverSettings`.

## Support

> [!CAUTION]
> **This module is a community module: it is not supported by the Jahia Engineering team**, and comes without any
> warranty. Try it on a copy of your environment before running it in production. Report any issue or idea
> through a GitHub issue, or through your access to https://support.jahia.com.
>
> **Fixing the errors changes the JCR, and can't be undone.** A scan only reads the content, but a fix writes to the
> repository with a system session, whatever the permissions on the node. Back up the repository before fixing errors
> in production, and read what each fix does in the [documentation of the checks](https://github.com/Jahia/content-integrity/blob/feat/store-data/docs/embedded-tests.md#summary).
