import {
    createTestSite,
    deleteTestSite,
    followFixAll,
    graphql,
    readFixAll,
    registerSlowFixCheck,
    requestAs,
    rootUser,
    runFixture,
    scan,
    SLOW_FIX_ERRORS,
    SLOW_FIX_PATH,
    startFixAll,
    unregisterSlowFixCheck,
    waitForFixAll
} from '../../support/integrity';
import {visitAdmin} from '../../support/adminPage';

const SITE = 'ciApiFixAllProgress';
const LOCKS = `/sites/${SITE}/contents/locks`;

/**
 * The fix of all the errors run in the background: its progress is pushed by the subscription contentIntegrityFixAll,
 * and read by the query fixAllExecution, until its outcome, the one that fixAllErrors returns.
 */
describe('Progress of the fix of all the errors', () => {
    before(() => {
        createTestSite(SITE);
        runFixture('checks/LockSanityCheck.groovy', {SITEKEY: SITE});
    });

    after(() => deleteTestSite(SITE));

    it('pushes the number of errors processed, then the outcome of the fix', () => {
        visitAdmin();
        scan(LOCKS, ['LockSanityCheck']).then(results => {
            const total = results.errors.length;
            expect(total).to.be.greaterThan(0);
            startFixAll(results.resultsId, []).then(id => {
                followFixAll(id).then(outcome => {
                    expect(outcome.errors).to.be.empty;
                    expect(outcome.completed).to.equal(true);
                    const processed = outcome.events.map(e => e.processed);
                    // Never decreasing, and an event only when new errors are processed
                    processed.slice(1).forEach((count, i) => expect(count, `event ${i + 1}`).to.be.at.least(processed[i]));
                    outcome.events.slice(0, -1).forEach(e => expect(e.status).to.equal('running'));
                    outcome.events.forEach(e => expect(e).to.deep.include({id, resultsID: results.resultsId, total}));
                    const last = outcome.events[outcome.events.length - 1];
                    expect(last).to.deep.include({status: 'finished', processed: total, fixed: total, failed: 0, skipped: 0, error: null});
                    expect(last.result).to.deep.equal({fixed: total, failed: 0, failedIds: [], skipped: 0, alreadyFixed: 0});
                });
                // Once over, the execution is read by its ID, and no fix runs anymore on the results
                readFixAll({id}).should('deep.include', {status: 'finished', processed: total});
                readFixAll({resultsID: results.resultsId}).should('be.null');
            });
        });
        scan(LOCKS, ['LockSanityCheck']).then(results => expect(results.errors).to.have.length(0));
        runFixture('checks/LockSanityCheck.groovy', {SITEKEY: SITE});
    });

    it('counts the errors already fixed as skipped', () => {
        visitAdmin();
        scan(LOCKS, ['LockSanityCheck']).then(results => {
            const total = results.errors.length;
            startFixAll(results.resultsId, []).then(id => followFixAll(id)).then(() => startFixAll(results.resultsId, [])).then(id => {
                followFixAll(id).its('events').then(events => {
                    expect(events[events.length - 1]).to.deep.include({status: 'finished', processed: total, fixed: 0, skipped: total});
                    expect(events[events.length - 1].result).to.deep.include({fixed: 0, alreadyFixed: total});
                });
            });
        });
        runFixture('checks/LockSanityCheck.groovy', {SITEKEY: SITE});
    });

    it('sends a single event for an unknown execution', () => {
        visitAdmin();
        followFixAll('unknown').then(outcome => {
            expect(outcome.completed).to.equal(true);
            expect(outcome.events).to.have.length(1);
            expect(outcome.events[0]).to.deep.include({id: 'unknown', status: 'Unknown execution ID', result: null});
        });
        readFixAll({id: 'unknown'}).should('be.null');
    });

    it('returns no execution for unknown results', () => {
        graphql('mutation { integrity: contentIntegrity { results: scanResultsDetails(id: "default_unknown") { startFixAllErrors } } }')
            .then(data => expect(data.integrity.results).to.be.null);
    });
});

const START_FIX_ALL = 'mutation($id: String!) { integrity: contentIntegrity { results: scanResultsDetails(id: $id) { startFixAllErrors } } }';
const FIX_ALL = 'mutation($id: String!) { integrity: contentIntegrity { results: scanResultsDetails(id: $id) { fixAllErrors { fixed } } } }';
const FIX_ERRORS = 'mutation($id: String!, $ids: [String]!) { integrity: contentIntegrity { results: scanResultsDetails(id: $id) { fixErrors(ids: $ids) { id fixed } } } }';

const expectRefusedWhileRunning = (body: any) => {
    expect(body.errors, 'GraphQL errors').to.have.length.greaterThan(0);
    expect(body.errors[0].message).to.contain('are being fixed by a fix of all the errors');
};

/**
 * CiSlowFixCheck waits on the fix of each of its errors: the fix of all of them lasts long enough to act while it runs.
 */
describe('Fix of all the errors which runs', () => {
    let resultsId: string;
    let errorIds: string[];

    before(() => registerSlowFixCheck());

    after(() => unregisterSlowFixCheck());

    beforeEach(() => {
        scan(SLOW_FIX_PATH, ['CiSlowFixCheck']).then(results => {
            expect(results.errors).to.have.length(SLOW_FIX_ERRORS);
            resultsId = results.resultsId;
            errorIds = results.errors.map(e => e.id);
        });
    });

    afterEach(() => waitForFixAll(resultsId));

    it('pushes the errors processed one after the other, until all of them', () => {
        visitAdmin();
        startFixAll(resultsId, []).then(id => followFixAll(id)).then(outcome => {
            expect(outcome.completed).to.equal(true);
            const running = outcome.events.filter(e => e.status === 'running');
            // An intermediate state, between the start and the end of the fix
            expect(running.some(e => e.processed > 0 && e.processed < SLOW_FIX_ERRORS), 'an event during the fix').to.equal(true);
            running.forEach(e => expect(e.fixed + e.failed + e.skipped).to.equal(e.processed));
            expect(outcome.events[outcome.events.length - 1]).to.deep.include({status: 'finished', total: SLOW_FIX_ERRORS, processed: SLOW_FIX_ERRORS, fixed: SLOW_FIX_ERRORS});
        });
    });

    it('is read by its results while it runs, and refuses the other fixes of their errors until it is over', () => {
        scan(SLOW_FIX_PATH, ['CiSlowFixCheck']).then(other => {
            startFixAll(resultsId, []).then(id => {
                readFixAll({resultsID: resultsId}).should('deep.include', {id, status: 'running', total: SLOW_FIX_ERRORS});
                requestAs(rootUser(), START_FIX_ALL, {id: resultsId}).then(expectRefusedWhileRunning);
                requestAs(rootUser(), FIX_ALL, {id: resultsId}).then(expectRefusedWhileRunning);
                // The last error, which the fix all has not reached yet
                requestAs(rootUser(), FIX_ERRORS, {id: resultsId, ids: [errorIds[errorIds.length - 1]]}).then(expectRefusedWhileRunning);
                // The fixes of other results are accepted
                requestAs(rootUser(), FIX_ERRORS, {id: other.resultsId, ids: [other.errors[0].id]}).then(body => {
                    expect(body.errors).to.be.undefined;
                    expect(body.data.integrity.results.fixErrors[0].fixed).to.equal(true);
                });
            });
            waitForFixAll(resultsId);
            readFixAll({resultsID: resultsId}).should('be.null');
            // Once over, the fixes of the results are accepted again
            requestAs(rootUser(), FIX_ALL, {id: resultsId}).then(body => {
                expect(body.errors).to.be.undefined;
                expect(body.data.integrity.results.fixAllErrors.fixed).to.equal(0);
            });
        });
    });
});
