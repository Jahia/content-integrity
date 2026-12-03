import {registerSlowFixCheck, scan, SLOW_FIX_ERRORS, SLOW_FIX_PATH, startFixAll, unregisterSlowFixCheck, waitForFixAll} from '../../support/integrity';
import {ADMIN_URL, confirmFix, FailingWebSocket, getDialog, getResultsTable, getScanLabel, selectInDropdown, visitLatestResults} from '../../support/adminPage';

// The query with which the page polls a fix all
const POLL_OPERATION = 'ContentIntegrityFixAllExecution';

// Apollo batches the queries, so a request carries one or several operations
const operationsOf = (body: unknown): string[] => (Array.isArray(body) ? body : [body]).map(o => o?.operationName);

const getProgress = (): Cypress.Chainable<JQuery<HTMLElement>> => cy.get('[data-fix-all-progress]', {timeout: 10000});

const getFixAllButton = (): Cypress.Chainable<JQuery<HTMLElement>> => cy.contains('button', 'Fix all');

/**
 * The progress of the fix, then its outcome: all the errors of CiSlowFixCheck are fixed
 */
const expectProgressThenOutcome = (): void => {
    getProgress().within(() => {
        cy.get('progress').should('have.attr', 'max', String(SLOW_FIX_ERRORS))
            .and('have.attr', 'aria-label', 'Progress of the fix of all the errors');
        cy.contains(new RegExp(`^\\d+ / ${SLOW_FIX_ERRORS} errors processed: \\d+ fixed, 0 not fixed, 0 skipped$`)).should('be.visible');
        // The progress moves on while the fix runs
        cy.get('progress').should($progress => expect(Number($progress.attr('value'))).to.be.greaterThan(0));
    });
    getFixAllButton().should('be.disabled');
    getDialog('Outcome of the fix', 30000).within(() => {
        cy.get('[data-fix-outcome=fixed]').should('have.text', `Fixed: ${SLOW_FIX_ERRORS}`);
        // Close is the one button of the dialog, and it has the focus
        cy.get('button').should('have.length', 1).and('contain.text', 'Close').and('have.focus');
        cy.contains('button', 'Close').click();
    });
    getProgress().should('not.exist');
    getFixAllButton().should('be.enabled');
};

/**
 * CiSlowFixCheck waits on the fix of each of its errors: the fix of all of them lasts long enough to follow its progress.
 */
describe('Progress of the fix of all the errors', () => {
    let resultsId: string;

    // About 16 seconds: the page is opened while the fix runs
    before(() => registerSlowFixCheck(800));

    after(() => unregisterSlowFixCheck());

    beforeEach(() => {
        scan(SLOW_FIX_PATH, ['CiSlowFixCheck']).then(results => {
            resultsId = results.resultsId;
        });
    });

    afterEach(() => waitForFixAll(resultsId));

    it('displays the number of errors processed next to the button, then the outcome', () => {
        visitLatestResults();
        getResultsTable();
        getFixAllButton().click();
        confirmFix(SLOW_FIX_ERRORS);
        // The confirmation closes once the fix is started, without waiting for its end
        cy.get('[role=dialog]').should('not.exist');
        expectProgressThenOutcome();
    });

    it('displays the progress of the fix which runs once the page is opened again', () => {
        startFixAll(resultsId, []).then(() => {
            visitLatestResults();
            expectProgressThenOutcome();
        });
    });

    it('polls the progress when the WebSocket connection fails', () => {
        cy.intercept('POST', '**/modules/graphql').as('graphql');
        getScanLabel(resultsId).then(label => {
            cy.login();
            cy.visit(ADMIN_URL, {
                onBeforeLoad: win => {
                    (win as unknown as { WebSocket: unknown }).WebSocket = FailingWebSocket;
                }
            });
            selectInDropdown('Scan', label);
        });
        getResultsTable();
        getFixAllButton().click();
        confirmFix(SLOW_FIX_ERRORS);
        expectProgressThenOutcome();
        cy.get<{ request: { body: unknown } }[]>('@graphql.all')
            .then(calls => calls.filter(c => operationsOf(c.request.body).includes(POLL_OPERATION)).length)
            .should('be.greaterThan', 1);
    });
});
