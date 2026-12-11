import {createTestSite, deleteTestSite, expectError, fixError, getErrors, graphql, runFixture, scan} from '../../support/integrity';

const SITE = 'ciApiFixAll';
const CHECKS = ['JCRLanguagePropertyCheck', 'LockSanityCheck', 'PagesSanityCheck', 'PropertyDefinitionsSanityCheck'];
const MISSING_MANDATORY = `/sites/${SITE}/contents/property-definitions/missing-mandatory`;

type FixAllResult = { fixed: number; failed: number; failedIds: string[]; skipped: number; alreadyFixed: number };

const fixAll = (resultsId: string, filters: string[]): Cypress.Chainable<FixAllResult> =>
    graphql('mutation($id: String!, $filters: [String]) { integrity: contentIntegrity { results: scanResultsDetails(id: $id, filters: $filters) { fixAll: fixAllErrors { fixed failed failedIds skipped alreadyFixed } } } }',
        {id: resultsId, filters}).then(data => data.integrity.results.fixAll as FixAllResult);

type FixAllReasons = { skippedReasons: { reason: string; count: number }[]; failures: { checkName: string; errorType: string; message: string; count: number }[] };

// Why errors are skipped or not fixed: run again on errors that a fix all leaves as they are, the same reasons are given
const fixAllReasons = (resultsId: string, filters: string[]): Cypress.Chainable<FixAllReasons> =>
    graphql('mutation($id: String!, $filters: [String]) { integrity: contentIntegrity { results: scanResultsDetails(id: $id, filters: $filters) { ' +
        'fixAll: fixAllErrors { skippedReasons { reason count } failures { checkName errorType message count } } } } }',
    {id: resultsId, filters}).then(data => data.integrity.results.fixAll as FixAllReasons);

/**
 * The language errors are fixed by their check. The missing template has no fix. The missing mandatory property is
 * fixed with a value typed by an administrator. The lock errors are fixed by their check, but do not block an XML import.
 */
describe('Fix of all the errors matching filters', () => {
    before(() => {
        createTestSite(SITE);
        runFixture('checks/JCRLanguagePropertyCheck.groovy', {SITEKEY: SITE});
        runFixture('checks/LockSanityCheck.groovy', {SITEKEY: SITE});
        runFixture('checks/PagesSanityCheck.groovy', {SITEKEY: SITE});
        runFixture('checks/PropertyDefinitionsSanityCheck.groovy', {SITEKEY: SITE});
    });

    after(() => {
        runFixture('checks/PropertyDefinitionsSanityCheck-cleanup.groovy', {SITEKEY: SITE});
        deleteTestSite(SITE);
    });

    it('fixes only the errors matching the filters, skips the unfixable ones, then counts them as already fixed', () => {
        scan(`/sites/${SITE}`, CHECKS).then(results => {
            const matching = results.errors.filter(e => ['JCRLanguagePropertyCheck', 'PagesSanityCheck'].includes(e.checkName));
            expect(matching.map(e => e.errorType)).to.have.members(['MISSING_JCR_LANGUAGE_PROP', 'INCONSISTENT_JCR_LANGUAGE_PROP', 'MISSING_TEMPLATE']);

            fixAll(results.resultsId, ['importError;true', 'checkName;JCRLanguagePropertyCheck']).then(outcome => {
                expect(outcome).to.deep.equal({fixed: 2, failed: 0, failedIds: [], skipped: 0, alreadyFixed: 0});
            });
            fixAll(results.resultsId, ['checkName;PagesSanityCheck']).then(outcome => {
                expect(outcome).to.deep.equal({fixed: 0, failed: 0, failedIds: [], skipped: 1, alreadyFixed: 0});
            });
            // The fixed status is stored with the results
            fixAll(results.resultsId, ['checkName;JCRLanguagePropertyCheck']).then(outcome => {
                expect(outcome).to.deep.equal({fixed: 0, failed: 0, failedIds: [], skipped: 0, alreadyFixed: 2});
            });
        });

        scan(`/sites/${SITE}`, CHECKS).then(results => {
            const types = results.errors.map(e => e.errorType);
            expect(types).to.not.include('MISSING_JCR_LANGUAGE_PROP');
            expect(types).to.not.include('INCONSISTENT_JCR_LANGUAGE_PROP');
            expect(types).to.include('MISSING_TEMPLATE');
            expect(types).to.include('INCONSISTENT_LOCK');
        });
    });

    it('skips the errors fixed with a typed value', () => {
        scan(`/sites/${SITE}`, CHECKS).then(results => {
            const error = results.errors.find(e => e.errorType === 'EMPTY_MANDATORY_PROPERTY' && e.nodePath === MISSING_MANDATORY);
            expect(error.fixWithValues).to.be.true;
            fixAll(results.resultsId, ['errorType;EMPTY_MANDATORY_PROPERTY']).then(outcome => {
                expect(outcome.fixed).to.equal(0);
                expect(outcome.skipped).to.be.greaterThan(0);
            });
        });
        scan(`/sites/${SITE}`, CHECKS).then(results => {
            expect(results.errors.filter(e => e.errorType === 'EMPTY_MANDATORY_PROPERTY' && e.nodePath === MISSING_MANDATORY)).to.have.length(1);
        });
    });

    it('skips the errors without fix, and the ones fixed with values', () => {
        scan(`/sites/${SITE}/contents/property-definitions`, ['PropertyDefinitionsSanityCheck']).then(results => {
            // A single value stored for a multiple definition, or the opposite, has no fix
            const noFix = results.errors.filter(e => e.errorType === 'INVALID_MULTI_VALUE_STATUS');
            // A value which breaks the constraints is fixed with a chosen value
            const chosen = results.errors.filter(e => e.errorType === 'INVALID_VALUE_CONSTRAINT');
            expect(noFix).to.have.length(1);
            expect(chosen).to.have.length(2);
            expect(noFix[0].fixable).to.be.false;
            fixAll(results.resultsId, ['errorType;INVALID_MULTI_VALUE_STATUS']).then(outcome => {
                expect(outcome).to.deep.equal({fixed: 0, failed: 0, failedIds: [], skipped: 1, alreadyFixed: 0});
            });
            fixAll(results.resultsId, ['errorType;INVALID_VALUE_CONSTRAINT']).then(outcome => {
                expect(outcome).to.deep.equal({fixed: 0, failed: 0, failedIds: [], skipped: chosen.length, alreadyFixed: 0});
            });
            fixAllReasons(results.resultsId, ['errorType;INVALID_MULTI_VALUE_STATUS']).its('skippedReasons').should('deep.equal', [{reason: 'NO_FIX', count: 1}]);
            fixAllReasons(results.resultsId, ['errorType;INVALID_VALUE_CONSTRAINT']).should('deep.equal', {skippedReasons: [{reason: 'TAKES_VALUES', count: chosen.length}], failures: []});
        });
    });

    it('keeps the reasons of the skips with the stored results', () => {
        scan(`/sites/${SITE}/contents/property-definitions`, ['PropertyDefinitionsSanityCheck']).then(results => {
            const noFix = results.errors.filter(e => e.errorType === 'INVALID_MULTI_VALUE_STATUS');
            const chosen = results.errors.filter(e => e.errorType === 'INVALID_VALUE_CONSTRAINT');
            // One fix of all per error type: the filters are keyed by the name of the column they filter
            fixAll(results.resultsId, ['errorType;INVALID_MULTI_VALUE_STATUS']).then(outcome => {
                expect(outcome.fixed).to.equal(0);
                expect(outcome.skipped).to.equal(noFix.length);
            });
            fixAll(results.resultsId, ['errorType;INVALID_VALUE_CONSTRAINT']).then(outcome => {
                expect(outcome.fixed).to.equal(0);
                expect(outcome.skipped).to.equal(chosen.length);
            });
            // The reasons are stored on the report of the scan, in the shape REASON:identifier
            graphql(`{ jcr { nodesByQuery(query: "select * from [integrity:scanReport] where [integrity:resultsId] = '${results.resultsId}'") { nodes { property(name: "integrity:skippedErrors") { values } } } } }`)
                .its('jcr.nodesByQuery.nodes.0.property.values').should('have.members', [
                    ...noFix.map(e => `NO_FIX:${e.id}`),
                    ...chosen.map(e => `TAKES_VALUES:${e.id}`)
                ]);
            // Read with the results, so an error skipped can be told from one which was never fixed
            getErrors(results.resultsId).then(errors => {
                noFix.forEach(e => expect(errors.find(x => x.id === e.id)?.fixSkipReason, `${e.errorType} on ${e.nodePath}`).to.equal('NO_FIX'));
                chosen.forEach(e => expect(errors.find(x => x.id === e.id)?.fixSkipReason, `${e.errorType} on ${e.nodePath}`).to.equal('TAKES_VALUES'));
            });
        });
    });

    it('counts as failed, and not as skipped, an error whose earlier fix has failed', () => {
        scan(`/sites/${SITE}/contents/property-definitions`, ['PropertyDefinitionsSanityCheck']).then(results => {
            const chosen = results.errors.filter(e => e.errorType === 'INVALID_VALUE_CONSTRAINT');
            expect(chosen).to.have.length(2);
            // Without values, the fix of an error fixed with values runs without fixing it
            fixError(results.resultsId, chosen[0].id).its('fixed').should('be.false');
            getErrors(results.resultsId).then(errors => expect(errors.find(e => e.id === chosen[0].id)?.fixFailed).to.be.true);
            fixAll(results.resultsId, ['errorType;INVALID_VALUE_CONSTRAINT']).then(outcome => {
                expect(outcome).to.deep.equal({fixed: 0, failed: 1, failedIds: [chosen[0].id], skipped: 1, alreadyFixed: 0});
            });
            fixAllReasons(results.resultsId, ['errorType;INVALID_VALUE_CONSTRAINT']).its('skippedReasons').should('deep.equal', [{reason: 'TAKES_VALUES', count: 1}]);
            // Its chip still tells the failure, with no reason of a skip
            getErrors(results.resultsId).then(errors => {
                const failed = errors.find(e => e.id === chosen[0].id);
                expect(failed?.fixFailed).to.be.true;
                expect(failed?.fixSkipReason).to.be.null;
            });
        });
    });

    it('returns the identifiers of the errors whose fix has failed', () => {
        // A site without page: its check flags a page as home, and finds none
        runFixture('checks/HomePageDeclarationCheck.groovy', {SITEKEY: SITE, SCENARIO: 'NO_PAGE'});
        scan(`/sites/${SITE}`, ['HomePageDeclarationCheck']).then(results => {
            const failing = results.errors.filter(e => e.errorType === 'NO_HOME');
            expect(failing).to.have.length(1);
            expect(failing[0].fixable).to.be.true;
            fixAll(results.resultsId, ['errorType;NO_HOME']).then(outcome => {
                expect(outcome).to.deep.equal({fixed: 0, failed: 1, failedIds: failing.map(e => e.id), skipped: 0, alreadyFixed: 0});
            });
            // The fix returns false without exception: it tells no message
            fixAllReasons(results.resultsId, ['errorType;NO_HOME']).should('deep.equal', {
                skippedReasons: [],
                failures: [{checkName: 'HomePageDeclarationCheck', errorType: 'NO_HOME', message: null, count: 1}]
            });
        });
        runFixture('checks/HomePageDeclarationCheck.groovy', {SITEKEY: SITE, SCENARIO: 'RESTORE'});
    });

    it('skips the errors whose node has been removed since the scan', () => {
        scan(`/sites/${SITE}/contents/property-definitions`, ['PropertyDefinitionsSanityCheck']).then(results => {
            const removed = results.errors.filter(e => e.nodePath.endsWith('/missing-mandatory') || e.nodePath.includes('/invalid-'));
            expect(removed).to.have.length.greaterThan(0);
            runFixture('checks/PropertyDefinitionsSanityCheck-cleanup.groovy', {SITEKEY: SITE});
            // Without its node, an error is not fixable: an error fixed with a value is not fixed without it
            getErrors(results.resultsId).then(errors => {
                errors.filter(e => removed.some(r => r.id === e.id)).forEach(e => expect(e.fixable, `${e.errorType} on ${e.nodePath}`).to.be.false);
            });
            fixAll(results.resultsId, []).then(outcome => {
                expect(outcome.failed).to.equal(0);
                expect(outcome.skipped).to.equal(results.errors.length);
            });
            // The errors without fix are skipped for this reason first, whatever their node
            fixAllReasons(results.resultsId, []).its('skippedReasons').then(reasons => {
                const nodeNotFound = reasons.find(r => r.reason === 'NODE_NOT_FOUND');
                expect(nodeNotFound?.count, 'NODE_NOT_FOUND').to.equal(results.errors.filter(e => e.fixable).length);
                expect(reasons.reduce((total, r) => total + r.count, 0)).to.equal(results.errors.length);
            });
        });
        runFixture('checks/PropertyDefinitionsSanityCheck.groovy', {SITEKEY: SITE});
    });

    it('fixes all the errors of the results without filter', () => {
        scan(`/sites/${SITE}/contents/locks`, ['LockSanityCheck']).then(results => {
            expect(results.errors).to.have.length.greaterThan(0);
            fixAll(results.resultsId, []).then(outcome => {
                expect(outcome).to.deep.equal({fixed: results.errors.length, failed: 0, failedIds: [], skipped: 0, alreadyFixed: 0});
            });
        });
        scan(`/sites/${SITE}/contents/locks`, ['LockSanityCheck']).then(results => expect(results.errors).to.have.length(0));
    });

    it('returns no results for an unknown ID', () => {
        graphql('mutation { integrity: contentIntegrity { results: scanResultsDetails(id: "default_unknown") { fixAll: fixAllErrors { fixed } } } }')
            .then(data => expect(data.integrity.results).to.be.null);
    });
});

/**
 * The fix of all the errors skips an error whose target can not be read anymore, instead of launching its fix into a
 * failure: the node of the error exists, but its translation, which the fix reads to repair it, was removed since the
 * scan.
 */
describe('Fix of all the errors on an unreadable target', () => {
    const SITE = 'ciApiFixAllUnreadable';
    const ROOT = `/sites/${SITE}/contents/property-definitions-mandatory-translation`;
    const NODE = `${ROOT}/mandatory-i18n`;

    before(() => {
        createTestSite(SITE);
        runFixture('checks/PropertyDefinitionsSanityCheck-mandatory-translation.groovy', {SITEKEY: SITE});
    });

    after(() => deleteTestSite(SITE));

    it('skips with UNREADABLE_TARGET an error whose translation was removed since the scan', () => {
        scan(ROOT, ['PropertyDefinitionsSanityCheck']).then(results => {
            // The mandatory property of the French translation is missing: the error carries its locale, and its fix
            // takes a typed value
            const error = expectError(results, 'EMPTY_MANDATORY_PROPERTY', NODE);
            expect(error.locale).to.equal('fr');
            expect(error.fixWithValues).to.be.true;
            expect(error.fixable).to.be.true;
            // The translation of the error is removed after the scan: the values of its fix can not be read
            runFixture('checks/PropertyDefinitionsSanityCheck-translation-removed.groovy', {NODEPATH: NODE, LOCALE: 'fr'});
            fixAll(results.resultsId, []).then(outcome => {
                expect(outcome).to.deep.equal({fixed: 0, failed: 0, failedIds: [], skipped: 1, alreadyFixed: 0});
            });
            fixAllReasons(results.resultsId, []).its('skippedReasons').should('deep.equal', [{reason: 'UNREADABLE_TARGET', count: 1}]);
            // The reason is kept with the stored results, so the error is told skipped and not never fixed
            getErrors(results.resultsId).then(errors =>
                expect(errors.find(e => e.id === error.id)?.fixSkipReason).to.equal('UNREADABLE_TARGET'));
        });
    });
});
