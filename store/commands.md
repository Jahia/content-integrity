## Karaf Shell commands

The content integrity service is available through the [Karaf console](https://academy.jahia.com/documentation/system-administrator/jahia/8/installing-and-configuring-jahia/installing-configuring-and-troubleshooting-jahia/configuring-jahia-features#osgi-ssh-console).

| Command | Purpose |
|---|---|
| [jcr:integrity-check](#jcrintegrity-check) | Runs a scan of the current tree and current workspace. |
| [jcr:integrity-printError](#jcrintegrity-printerror) | Prints out some extended information about an error. |
| [jcr:integrity-printChecks](#jcrintegrity-printchecks) | Prints out the currently registered checks. |
| [jcr:integrity-printTestResults](#jcrintegrity-printtestresults) | Reprints the result of a previous test. |
| [jcr:integrity-configureCheck](#jcrintegrity-configurecheck) | Configures a registered integrity check. |
| [jcr:integrity-fix](#jcrintegrity-fix) | Fixes some errors of a scan. |

Use `jcr:cd {path}` to position yourself on the node from which you want to start the scan.

Use `jcr:workspace {workspace}` if you want to change the workspace to scan.

Use `jcr:integrity-check` to run a content integrity test.

```text
jahia@dx()> jcr:cd /sites/mySite/
/sites/mySite
jahia@dx()> jcr:integrity-check
Content integrity tested in 128 ms
No error found
jahia@dx()>
```

## jcr:integrity-check

Runs a scan of the current tree and current workspace.

**Options:**

| Name | alias | Value | Mandatory | Multiple | Description |
|---|---|:---:|:---:|:---:|---|
| -l | --limit | positive integer, [20] | | | Specifies the maximum number of errors to print out |
| -x | --exclude | string | | x | Specifies one or several subtrees to exclude |
| -c | --checks | string | | x | Specifies the checks to execute, specified by their ID. Only the specified checks will be executed during the current scan, no matter the global configuration. The check IDs can also be prefixed with ':' to specify a check to be skipped. In such case, the scan will execute all the currently active checks but those specified to be skipped during the current scan. |
| --skipMP | | | | | If specified, the virtual nodes are excluded from the scan |

**Examples:**

```text
jcr:cd /sites/mySite/
jcr:workspace live
jcr:integrity-check -l 10

jcr:cd /sites
jcr:integrity-check -x /sites/aHugeSite
jcr:integrity-check -x /sites/aHugeSite -x /sites/anotherHugeSite/files
```

A scan can be interrupted before the end of its execution. Refer to the section "Scan interruption" of the FAQ tab for more details.

## jcr:integrity-printError

Prints out some extended information about an error.

**Argument:**

| Value | Mandatory | Multiple | Description |
|:---:|:---:|:---:|---|
| string | x | x | ID of the error(s) to print out |

**Options:**

| Name | alias | Value | Mandatory | Multiple | Description |
|---|---|:---:|:---:|:---:|---|
| -t | --test | string | | | ID of the test from which to load the error. Latest test used if not defined |

**Example:**

```text
jcr:cd /sites/mySite/
jcr:integrity-check
Content integrity tested in 44 seconds (44609 ms)
ID | Fixed | Error                          | Workspace | UUID                                 | Node type         | Locale | Message
--------------------------------------------------------------------------------------------------------------------------------------------------------
0  |       | PropertyConstraintsSanityCheck | default   | c847913d-64f1-4c23-a6f6-1b7833f8024f | jnt:page          | fr     | Missing mandatory property
1  |       | PropertyConstraintsSanityCheck | default   | a60dc57a-0bd3-4908-9b58-7e60dc558a34 | jnt:page          | fr     | Missing mandatory property
2  |       | PropertyConstraintsSanityCheck | default   | dbb81015-5cac-4887-90d5-68c9be704ac8 | mynt:internalLink | fr     | Missing mandatory property

jahia@dx()> jcr:integrity-printError 2
ID             | 2
Check name     | PropertyConstraintsSanityCheck
Check ID       | PropertyConstraintsSanityCheck
Fixed          | false
Workspace      | default
Locale         | fr
Path           | /sites/mySite/home/missions/internalLink-3
UUID           | dbb81015-5cac-4887-90d5-68c9be704ac8
Node type      | mynt:internalLink
Mixin types    |
Message        | Missing mandatory property
property-name  | node
error-type     | EMPTY_MANDATORY_PROPERTY
declaring-type | mynt:internalLink
```

## jcr:integrity-printChecks

Prints out the currently registered checks.

**Options:**

| Name | alias | Value | Mandatory | Multiple | Description |
|---|---|:---:|:---:|:---:|---|
| -l | --outputLevel | [simple] , full | | | Specifies the output level to use |

**Example:**

```text
jahia@dx()> jcr:integrity-printChecks
Integrity checks (26):
   FlatStorageCheck (id: FlatStorageCheck, priority: 0.0, enabled: true)
   AceSanityCheck (id: AceSanityCheck, priority: 100.0, enabled: true)
   [...]
   LivePropertiesCheck (id: LivePropertiesCheck, priority: 100.0, enabled: false)
   [...]
   WorkspaceSpecificDefinitionsCheck (id: WorkspaceSpecificDefinitionsCheck, priority: 100.0, enabled: true)
```

## jcr:integrity-printTestResults

Allows to reprint the result of a previous test.

**Argument:**

| Value | Mandatory | Multiple | Description |
|:---:|:---:|:---:|---|
| string | | | ID of the test whose results to print. Latest test used if not defined |

**Options:**

| Name | alias | Value | Mandatory | Multiple | Description |
|---|---|:---:|:---:|:---:|---|
| -l | --limit | positive integer, [20] | | | Specifies the maximum number of errors to print out |
| -d | --dump | | | | Dumps the errors into report files in temp/content-integrity/ if used. The limit option is ignored when dumping |
| -u | --upload | | | | Uploads the report files in the JCR instead of writing in on the filesystem. This option has no effect if not combined with `-d` |
| -ef | --excludeFixedErrors | | | | Leaves out the errors which are already fixed |

**Example:**

```text
jahia@dx()> jcr:integrity-check
Content integrity tested in 141 ms
No error found
jahia@dx()> jcr:integrity-printTestResults -d
Dumped into /usr/local/tomcat/temp/content-integrity/default_2026_10_30-13_34_15_786-full.csv
Dumped into /usr/local/tomcat/temp/content-integrity/default_2026_10_30-13_34_15_786-full.xlsx
```

## jcr:integrity-configureCheck

Allows to configure a registered integrity check.

> [!NOTE]
> For the moment, the configuration is reset when restarting the module implementing the check, or when restarting the server.

**Options:**

| Name | alias | Value | Mandatory | Multiple | Description |
|---|---|:---:|:---:|:---:|---|
| -id | | string | x | | Specifies the identifier of the integrity check to configure |
| -e | --enabled | true, false | | | Enables the integrity check if `true`, disable it if `false`. Do not change the current status if not defined |
| -p | --param | string | | | Name of the parameter to configure. Depends on the integrity check specified with `-id`. If no value is specified, the current value is printed out |
| -v | --value | string | | | Value of the parameter to configure. Depends on the parameter specified with `-p`. Depends on the integrity check specified with `-id` |
| -rp | --resetParam | string | | | Name of the parameter to reset to its default value |
| -pc | --printConfigs | string | | | Print all the configurations of the specified check |

**Example:**

```text
jahia@dx()> jcr:integrity-printChecks
Integrity checks (26):
   FlatStorageCheck (id: FlatStorageCheck, priority: 0.0, enabled: true)
   [...]
jahia@dx()> jcr:integrity-configureCheck -id FlatStorageCheck -e false
jahia@dx()> jcr:integrity-printChecks
Integrity checks (26):
   FlatStorageCheck (id: FlatStorageCheck, priority: 0.0, enabled: false)
   [...]
jahia@dx()> jcr:integrity-configureCheck -id FlatStorageCheck -pc
FlatStorageCheck:
    threshold = 500 (Number of children nodes beyond which an error is raised)
jahia@dx()> jcr:integrity-configureCheck -id FlatStorageCheck -p threshold
FlatStorageCheck: threshold = 500
jahia@dx()> jcr:integrity-configureCheck -id FlatStorageCheck -p threshold -v 200
FlatStorageCheck: threshold = 200
jahia@dx()> jcr:integrity-configureCheck -id FlatStorageCheck -rp threshold
FlatStorageCheck: threshold = 500
```

## jcr:integrity-fix

Fixes some errors of a scan, using the fix provided by the check which has detected them. The errors are specified by their ID, as printed by `jcr:integrity-printTestResults`, or `*` for all the errors which are not fixed yet.

> [!CAUTION]
> Fixing the errors changes the JCR, and can't be undone. Back up the repository before fixing errors in production. This command is not controlled by the permissions of the module, since the access to the console already requires to be a system administrator.

**Options:**

| Name | alias | Value | Mandatory | Multiple | Description |
|---|---|:---:|:---:|:---:|---|
| -t | --test | string | | | ID of the scan from which to load the errors. Latest scan used if not defined |

**Example:**

```text
jahia@dx()> jcr:integrity-fix 3 7
Fixed the error id=3
Impossible to fix the error id=7
jahia@dx()> jcr:integrity-fix *
```

Not every error type can be fixed automatically. When a check provides no fix for an error, the error is reported as impossible to fix.
