## Prerequisites

- Jahia 8.1.5.0 or later.
- The modules `default`, `graphql-dxm-provider` and `serverSettings`.

## Install the module

The module installs from the module management screen of Jahia Administration, or by deploying its JAR.

> [!CAUTION]
> This module is a community module, and comes without any warranty. Try it on a copy of your environment before
> running it in production.

## Configure the permissions

Three permissions, granted at server level, control the feature:

| Permission | What it allows |
|---|---|
| `adminContentIntegrity` | Run an integrity scan, configure the checks and read the results. |
| `adminContentIntegrityFix` | Fix the errors, one at a time or all the errors matching the filters. |
| `adminContentIntegrityDelete` | Delete the results of a scan, or of all the scans, with their CSV and XLSX reports, which can't be undone. |

By default, the three permissions are added to the role `server-administrator` only. Any server administrator is thus able to use the feature, to fix the errors and to delete the results.

To delegate the scans only, grant a server role holding `adminContentIntegrity`, plus `administrationAccess` to open the administration.

### The permission to fix

A fix writes to the repository with a system session, whatever the ACL of the fixed node, so `adminContentIntegrityFix` is not granted by `adminContentIntegrity`. Without it, the administration screen offers no fix, and the GraphQL fields `fixError` and `fixAllErrors` are refused.

### The permission to delete

`adminContentIntegrityDelete` is not granted by `adminContentIntegrity` either. Without it, the administration screen offers no deletion, and the GraphQL fields `deleteScanResults` and `deleteAllScanResults` are refused. The deletion also requires to read the reports, which only the server administrators do.

### The Karaf console

The command `jcr:integrity-fix` of the Karaf console is not controlled by these permissions, since the access to the console already requires to be a system administrator.
