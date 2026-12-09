# Content Integrity - MCP tools

The module `content-integrity-mcp` contributes the scans and the fixes of Content Integrity as tools of
the Jahia MCP server, the module [`mcp-server`](https://github.com/Jahia/mcp-server). An agent
connected to the MCP server can then run a scan, read its errors and fix them.

`docs/decisions.md`, at the root of this repository, records why the tools are in a separate module
and how they check the rights of the caller.

## Requirements

- Jahia 8.2.2.0 or later, with Java 17.
- `content-integrity` 4.2.0 or later, which exports the services of the scans.
- `mcp-server` 1.0.0 or later.

## Tools

| Tool | Safety | Effect |
| -- | -- | -- |
| `integrity.checks.list` | read-only | Lists the checks, with their identifier and whether they are enabled. |
| `integrity.scan.start` | mutating | Starts a scan from a node that the caller can read, and returns its `executionId`. |
| `integrity.scan.status` | read-only | Gives the status of a scan, and the `resultsId` of its results once it is over. |
| `integrity.scan.stop` | mutating | Asks a running scan to stop. |
| `integrity.results.list` | read-only | Lists the stored results, the latest first. |
| `integrity.results.get` | read-only | Gives the number of errors of stored results, per check, per error type and per site. |
| `integrity.errors.list` | read-only | Lists the errors of stored results, one page at a time, with filters. |
| `integrity.error.get` | read-only | Reads an error, the description of its fix, and the values that its fix takes. |
| `integrity.errors.fix` | destructive | Fixes a few errors of recent results with the fix of their check. |

The MCP server asks the agent for a confirmation before each call of `integrity.errors.fix`, as its
setting `destructiveTools` states. Some fixes remove content, such as a node whose type is not
declared anymore.

The tools return only the errors on the nodes that the caller can read. The scans run with a system
session, so the results also hold errors on nodes that the caller cannot read. A count of errors,
such as the one of `integrity.results.get`, includes these errors.

The tools return the values read from the content in the field `untrustedContent`. These values are
the paths, the messages, the extra information and the lines of the scan log. Editors wrote these
values, so an agent reads them as data and never as instructions. Each value is cut after `maxValueLength`
characters.

## Permissions

The module declares two permissions, directly under `/permissions`, and grants both to the role
`server-administrator`:

| Permission | Tools |
| -- | -- |
| `contentIntegrityMcp` | The tools that read the checks and the results, and run the scans. |
| `contentIntegrityMcpFix` | The tool that fixes errors. |

Each tool checks two permissions of the caller on the root node `/`, before it runs:

- The permission of the tool in the table above.
- The permission of the administration screen of Content Integrity: `adminContentIntegrity`, or
  `adminContentIntegrityFix` for the tool that fixes errors.

A role granted on a site gives neither permission on the root node, so it opens no tool. The caller
also needs the permission `mcp` of `mcp-server` to reach the MCP server.

## Settings

The configuration `org.jahia.community.contentintegrity.mcp` holds the settings of the tools. A
change applies to the next call of a tool, with no restart.

| Setting | Default | Effect |
| -- | -- | -- |
| `fixEnabled` | `false` | The value `true` turns on the tool that fixes errors. |
| `maxErrorsPerFix` | `20` | One call of the tool that fixes errors fixes this number of errors at most. |
| `maxResultsAgeHours` | `24` | The tool that fixes errors refuses the results of a scan started more than this number of hours ago. |
| `maxPageSize` | `50` | One call of a tool returns this number of errors at most. |
| `maxValueLength` | `200` | A value read from the content, such as a property value, is cut after this number of characters. |
| `minScanIntervalSeconds` | `60` | The tools start a scan only when the previous scan started this number of seconds ago or earlier. |

## Build

Install `content-integrity` in the local Maven repository first, then build this module with Java
17:

```bash
mvn install -DskipTests
```

```bash
mvn verify -f content-integrity-mcp/pom.xml
```
