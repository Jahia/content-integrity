import {createTestSite, deleteTestSite, rootUser, runFixture, scan} from '../../support/integrity';
import {configureTools, mcpCall, mcpCallConfirmed, mcpRequest, retryUntil, scanWithTools, TOOLS} from '../../support/mcp';

// The tools of content-integrity-mcp, called through the MCP server of Jahia. These tests need the modules mcp-server and
// content-integrity-mcp, which the provisioning manifest and the build of the CI install.
const SITE = 'ciMcp';
const CONTENTS = `/sites/${SITE}/contents`;
const VISIBLE = `${CONTENTS}/mcp-visible/inconsistent-lock`;
const HIDDEN = `${CONTENTS}/mcp-hidden/inconsistent-lock`;
const user = (profile: string) => ({username: `ci-${SITE}-${profile}`, password: `ci-${SITE}-${profile}-Pwd1!`});
const OPERATOR = user('operator');
const FIXER = user('fixer');
const MCP_ONLY = user('mcponly');

const pathsOf = (errors: any[]): string[] => errors.map(e => e.untrustedContent.path);
const errorOn = (errors: any[], path: string) => errors.find(e => e.untrustedContent.path === path);

describe('Tools of the MCP server', () => {
    let resultsId: string;

    before(() => {
        createTestSite(SITE);
        runFixture('mcp/mcpTools.groovy', {SITEKEY: SITE});
        // The tests start several scans in a row
        configureTools({fixEnabled: 'false', minScanIntervalSeconds: '0'});
        scanWithTools(CONTENTS, ['LockSanityCheck']).then(id => {
            resultsId = id;
        });
    });

    after(() => {
        configureTools({fixEnabled: 'false', minScanIntervalSeconds: '60'});
        runFixture('mcp/mcpTools-cleanup.groovy', {SITEKEY: SITE});
        deleteTestSite(SITE);
    });

    it('lists the tools, with the fix as a destructive tool', () => {
        mcpRequest(rootUser(), 'tools/list').then(body => {
            const tools = body.result.tools.filter((tool: any) => tool.name.startsWith('integrity.'));
            expect(tools.map((tool: any) => tool.name)).to.have.members(TOOLS);
            const fix = tools.find((tool: any) => tool.name === 'integrity.errors.fix');
            expect(fix.annotations.destructiveHint, 'Annotations of integrity.errors.fix').to.be.true;
            const list = tools.find((tool: any) => tool.name === 'integrity.errors.list');
            expect(list.annotations.readOnlyHint, 'Annotations of integrity.errors.list').to.be.true;
        });
    });

    it('lists the checks', () => {
        mcpCall('integrity.checks.list').then(payload => {
            const lock = payload.checks.find((check: any) => check.name === 'LockSanityCheck');
            expect(lock, 'LockSanityCheck').to.exist;
            expect(lock.fixable).to.be.true;
        });
    });

    it('reads the results of a scan started with the tools', () => {
        mcpCall('integrity.results.list').then(payload => {
            expect(payload.results.map((r: any) => r.resultsId)).to.include(resultsId);
        });
        mcpCall('integrity.results.get', {resultsId}).then(payload => {
            expect(payload.matchingErrorCount).to.equal(2);
            expect(payload.errorCountByColumn.errorType.INCONSISTENT_LOCK).to.equal(2);
            expect(payload.untrustedContent.scannedPath).to.equal(CONTENTS);
        });
        mcpCall('integrity.errors.list', {resultsId, filters: {errorType: 'INCONSISTENT_LOCK'}}).then(payload => {
            expect(pathsOf(payload.errors)).to.have.members([VISIBLE, HIDDEN]);
            return mcpCall('integrity.error.get', {resultsId, errorId: errorOn(payload.errors, VISIBLE).errorId});
        }).then(error => {
            expect(error.checkName).to.equal('LockSanityCheck');
            expect(error.fixable).to.be.true;
            expect(error.fixDescription, 'Description of the fix').to.be.a('string').and.not.be.empty;
        });
    });

    it('returns only the errors on the nodes that the caller can read', () => {
        let hiddenErrorId: string;
        mcpCall('integrity.errors.list', {resultsId}).then(payload => {
            hiddenErrorId = errorOn(payload.errors, HIDDEN).errorId;
        });
        mcpCall('integrity.errors.list', {resultsId}, OPERATOR).then(payload => {
            expect(pathsOf(payload.errors)).to.deep.equal([VISIBLE]);
            expect(payload.skippedUnreadableCount).to.equal(1);
        });
        cy.then(() => mcpCall('integrity.error.get', {resultsId, errorId: hiddenErrorId}, OPERATOR)).then(payload => {
            expect(payload.error.code).to.equal('not_found');
        });
    });

    it('starts a scan only from a node that the caller can read', () => {
        mcpCall('integrity.scan.start', {path: `${CONTENTS}/mcp-hidden`, checks: ['LockSanityCheck']}, OPERATOR).then(payload => {
            expect(payload.error.code).to.equal('not_found');
        });
        scanWithTools(`${CONTENTS}/mcp-visible`, ['LockSanityCheck'], OPERATOR).then(id => {
            mcpCall('integrity.results.get', {resultsId: id}).its('matchingErrorCount').should('equal', 1);
        });
    });

    it('refuses the tools to a user without the permission of the module', () => {
        mcpCall('integrity.checks.list', {}, MCP_ONLY).then(payload => {
            expect(payload.error.code).to.equal('forbidden');
            expect(payload.error.message).to.contain('adminContentIntegrity');
        });
    });

    it('does not fix the errors while the fix is turned off', () => {
        mcpCall('integrity.errors.list', {resultsId}).then(payload => {
            return mcpCallConfirmed('integrity.errors.fix', {resultsId, errorIds: [errorOn(payload.errors, VISIBLE).errorId]}, FIXER);
        }).then(payload => {
            expect(payload.error.code).to.equal('unavailable');
        });
    });

    it('fixes an error once the fix is turned on, for a user with the permissions to fix', () => {
        configureTools({fixEnabled: 'true', minScanIntervalSeconds: '0'});
        scanWithTools(CONTENTS, ['LockSanityCheck']).then(id => {
            mcpCall('integrity.errors.list', {resultsId: id}).then(payload => {
                const input = {resultsId: id, errorIds: [errorOn(payload.errors, VISIBLE).errorId]};
                mcpCallConfirmed('integrity.errors.fix', input, OPERATOR).its('error.code').should('equal', 'forbidden');
                // ConfigAdmin applies the change of the settings on its own thread
                retryUntil(() => mcpCallConfirmed('integrity.errors.fix', input, FIXER), result => result.error?.code !== 'unavailable')
                    .then(result => {
                        expect(result.error, JSON.stringify(result.error)).to.be.undefined;
                        expect(result.fixedCount).to.equal(1);
                        expect(result.errors[0].outcome).to.equal('fixed');
                    });
            });
        });
        scan(`${CONTENTS}/mcp-visible`, ['LockSanityCheck']).its('errors').should('have.length', 0);
    });
});
