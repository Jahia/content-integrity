# Architectural decisions

This file records the decisions that shape future work on the module. Each entry gives its date, the
decision, its context, the tradeoff and the consequences.

## The service layer runs the scans and the fixes of all the errors

- **Date**: 2026-12-09
- **Decision**: The OSGi services `ScanExecutionService` and `ScanResultsService` run the scans and
  the fixes of all the errors, and keep the state of their executions. The GraphQL classes call
  these services and add no logic of their own.
- **Context**: Before this change, the GraphQL classes `GqlIntegrityScan`, `GqlFixAllExecution` and
  `GqlScanResults` held this logic and this state in static fields. So the tools of the Jahia MCP
  server could not start a scan that the administration screen sees. They also could not apply the
  rule of one scan at a time.
- **Tradeoff**: The exported package `org.jahia.modules.contentintegrity.api` gets seven new types
  and four moved types, and the module must keep them stable. The services check no permission, so each client checks
  the permissions of the current user itself.
- **Consequences**: A scan or a fix started by any client is visible to every other client. The
  classes `ContentIntegrityResults`, `ContentIntegrityResultsSummary`, `ContentIntegrityReport` and
  `ConcurrentExecutionException` moved from the internal packages to the exported package, because
  `ContentIntegrityService` returns or throws them. `FixAllOutcome` counts the skipped errors by
  `FixSkipReason`, the type of the reason that `ContentIntegrityError` stores. The fix of all the errors of
  `ScanResultsDetails` skips with the reason `UNREADABLE_TARGET` an error whose fix values cannot be read, when
  `ContentIntegrityService.getFixValuesDefinition()` throws `RepositoryException`. Modules outside this repository, including a private module outside the Jahia
  organization, import the exported package, so a change of one of its types must be checked against them.

## The tools of the MCP server are in a separate bundle

- **Date**: 2026-12-09
- **Decision**: The bundle `content-integrity-mcp` contributes the tools of Content Integrity to the
  Jahia MCP server, the module `mcp-server`. The bundle is in a folder of this repository, with its
  own `pom.xml`. The module `content-integrity` does not depend on `mcp-server`.
- **Context**: The tool interface of `mcp-server` is compiled for Java 17 and Jahia 8.2. The module
  `content-integrity` is compiled for Java 11 and runs on Jahia 8.1.5 and later.
- **Tradeoff**: The repository builds and releases two artifacts. A server that wants the tools
  installs a second module.
- **Consequences**: `content-integrity` keeps its support of Jahia 8.1. The bundle
  `content-integrity-mcp` requires Jahia 8.2, `mcp-server`, and the version of `content-integrity`
  that exports the services of the previous decision.

## Each tool requires two permissions on the root node

- **Date**: 2026-12-09
- **Decision**: The module declares two permissions directly under `/permissions`:
  `contentIntegrityMcp` for the tools that read and scan, and `contentIntegrityMcpFix` for the tool
  that fixes errors. The module grants both to the role `server-administrator` only. Each tool also
  requires the permission of the administration screen on the root node `/`: `adminContentIntegrity`,
  or `adminContentIntegrityFix` for a fix.
- **Context**: A scan and a fix run with a system session, so the JCR rights of the caller protect
  no node. ADR 0021 of `mcp-server` authorizes each tool by one Jahia permission, and checks it on
  the server or on one site. A permission below `/permissions/admin` is granted with every role
  that holds `admin`.
- **Tradeoff**: An administrator grants two permissions to open a tool to a role. A role granted on
  a site never opens a tool.
- **Consequences**: A role can use the administration screen without the tools, and the opposite is
  not possible. Some versions of `mcp-server` do not check the permission of a tool. With these
  versions, the tool still checks the permissions on the root node itself.

## The tool that fixes errors is off by default

- **Date**: 2026-12-09
- **Decision**: The tool that fixes errors is a destructive tool of `mcp-server`, so each call asks
  for a confirmation. A setting of `content-integrity-mcp` turns the tool on, and its default value
  turns it off. The tools do not fix all the errors, do not delete stored results, and do not change
  the configuration of a check.
- **Context**: A fix writes to the JCR with a system session, and it cannot be undone. ADR 0020 of
  `mcp-server` states that the confirmation stops an accident, and does not stop an agent that a
  prompt injection controls. The errors of a scan contain values that editors wrote.
- **Tradeoff**: An administrator changes a setting before an agent can fix an error.
- **Consequences**: Each call of the tool fixes a list of errors given by their identifiers, with a
  maximum number of errors per call.

## A scan starts from a node that the caller can read

- **Date**: 2026-12-09
- **Decision**: A tool accepts any start node of a scan, the root node `/` included. The JCR session
  of the caller must be able to read that node. The tools return only the errors whose node the
  session of the caller can read.
- **Context**: The scan runs with a system session, so it reads nodes that the caller cannot read.
- **Tradeoff**: A server administrator can scan and read every node, users and access control
  entries included. An error on a node that the caller cannot read is counted, and its details are
  not returned.
- **Consequences**: The tools apply no fixed list of allowed paths, and the content boundary of
  `mcp-server` (ADR 0015) does not apply to them.

## The tools return the text of the content apart, as untrusted data

- **Date**: 2026-12-09
- **Decision**: The tools return the values read from the content in a field named `untrustedContent`.
  The paths, the messages, the extra information, the choices of a fix and the lines of the scan log
  are in this field. Each value is cut after `maxValueLength` characters, 200 by default. The
  description of each tool states that the field holds data and never instructions.
- **Context**: Editors write the content that a scan reads. A value can hold text written to steer
  the agent that reads the output of a tool, and the fix tool can remove content.
- **Tradeoff**: The field and the cut do not stop a prompt injection. They make the boundary visible
  to the agent and limit the size of the injected text. An agent that needs a full value reads it in
  Jahia.
- **Consequences**: A new tool, or a new field of a tool, puts every value read from the content
  under `untrustedContent`. The audit of the MCP server records the tool, the caller and the outcome,
  and no value read from the content.


## Version 5.0.0 builds the administration screen with Vite and requires Jahia 8.2.2

- **Date**: 2026-12-18
- **Decision**: The administration screen is built with Vite and `@jahia/vite-federation-plugin`,
  and the module requires Jahia 8.2.2.0 and app-shell 4. The exported package
  `org.jahia.modules.contentintegrity.api` keeps its own version, 4.2.0, apart from the version of
  the bundle.
- **Context**: app-shell 3, which Jahia 8.1 ships, loads only a webpack build. app-shell 5 loads
  only a Vite build. app-shell 4, which Jahia 8.2.2 ships, loads both. The bundle moves to 5.0.0
  because it drops Jahia 8.1, and its API does not change.
- **Tradeoff**: A Jahia 8.1 server stays on the 4.x versions. The front-end items of the Jahia
  baseline that keep Jahia 8.1 ship in 4.x first, so a fix of the 4.x line does not need this build.
- **Consequences**: The decision "The tools of the MCP server are in a separate bundle" no longer
  keeps Jahia 8.1 from 5.0.0. A change of the API sets the version of its package in `pom.xml`, and
  the modules which extend Content Integrity import that version, not the version of the bundle.
