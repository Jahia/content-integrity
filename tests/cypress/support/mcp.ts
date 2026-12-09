import {rootUser, User} from './integrity';

// The client of the MCP server of Jahia, for the tests of the tools of content-integrity-mcp. Each call authenticates the
// user with HTTP basic authentication, and the cookie of its session is removed afterwards, so the next call of another
// user does not reuse it.

export const CONFIG_PID = 'org.jahia.community.contentintegrity.mcp';

export const TOOLS = [
    'integrity.checks.list',
    'integrity.results.list',
    'integrity.results.get',
    'integrity.errors.list',
    'integrity.error.get',
    'integrity.scan.start',
    'integrity.scan.status',
    'integrity.scan.stop',
    'integrity.errors.fix'
];

export const mcpRequest = (user: User, method: string, params: Record<string, unknown> = {}): Cypress.Chainable<any> =>
    cy.request({
        method: 'POST',
        url: '/modules/mcp',
        headers: {'Content-Type': 'application/json'},
        auth: user,
        body: {jsonrpc: '2.0', id: 1, method, params},
        failOnStatusCode: false,
        log: false
    }).then(response => {
        cy.clearAllCookies();
        return cy.wrap(response.body, {log: false});
    });

/**
 * Calls a tool, and yields its payload: the result of the tool, or {error: {code, message, hint}} when it refuses the call.
 */
export const mcpCall = (tool: string, input: Record<string, unknown> = {}, user: User = rootUser()): Cypress.Chainable<any> =>
    mcpRequest(user, 'tools/call', {name: tool, arguments: input}).then(body => {
        expect(body.result, `Answer of ${tool}: ${JSON.stringify(body)}`).to.exist;
        return JSON.parse(body.result.content[0].text);
    });

/**
 * Calls a destructive tool: the MCP server answers the first call with a confirmation token, and the second call, with the
 * same input and the token, runs the tool.
 */
export const mcpCallConfirmed = (tool: string, input: Record<string, unknown>, user: User = rootUser()): Cypress.Chainable<any> =>
    mcpCall(tool, input, user).then(payload => {
        if (payload.error?.code !== 'confirmation_required') {
            return cy.wrap(payload, {log: false});
        }

        return mcpCall(tool, {...input, confirmationToken: payload.error.details.token}, user);
    });

/**
 * Changes the settings of the tools. ConfigAdmin applies them on its own thread, so the caller waits for their effect.
 */
export const configureTools = (properties: Record<string, string>): void => {
    cy.runProvisioningScript({
        script: {fileContent: JSON.stringify([{editConfiguration: CONFIG_PID, properties}]), type: 'application/json'}
    });
};

/**
 * Repeats a call until its payload matches, as after a change of the settings.
 */
export const retryUntil = (call: () => Cypress.Chainable<any>, matches: (payload: any) => boolean, attempts = 20): Cypress.Chainable<any> =>
    call().then(payload => {
        if (matches(payload) || attempts <= 1) {
            return cy.wrap(payload, {log: false});
        }

        cy.wait(500, {log: false});
        return retryUntil(call, matches, attempts - 1);
    });

/**
 * Starts a scan with the tools, waits until it is over, and yields its resultsId.
 */
export const scanWithTools = (path: string, checks: string[], user: User = rootUser()): Cypress.Chainable<string> =>
    // A change of minScanIntervalSeconds may not apply yet: the start is repeated while it is rate limited
    retryUntil(() => mcpCall('integrity.scan.start', {path, checks}, user), started => started.error?.code !== 'rate_limited', 130).then(started => {
        expect(started.error, `Start of the scan: ${JSON.stringify(started.error)}`).to.be.undefined;
        return retryUntil(() => mcpCall('integrity.scan.status', {executionId: started.executionId}, user),
            status => status.status !== 'running', 120);
    }).then(status => {
        expect(status.status, `Status of the scan: ${JSON.stringify(status)}`).to.equal('finished');
        return status.resultsId as string;
    });
