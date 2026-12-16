import {createTestSite, deleteTestSite, getErrors, graphql, readExecution, rootUser, runFixture, scan, startScan, waitForExecution} from '../../support/integrity';

const SITE = 'ciApiScan';
const CONTENTS = `/sites/${SITE}/contents`;
const LOCKS = `${CONTENTS}/locks`;

describe('Scan API', () => {
    before(() => {
        createTestSite(SITE);
        runFixture('checks/LockSanityCheck.groovy', {SITEKEY: SITE});
        // Errors in a language, beside the lock errors, which have none
        runFixture('checks/JCRLanguagePropertyCheck.groovy', {SITEKEY: SITE});
    });

    after(() => deleteTestSite(SITE));

    it('does nothing when no check is selected', () => {
        startScan({startNode: LOCKS, checks: []}).then(id => waitForExecution(id)).then(execution => {
            expect(execution.status).to.equal('finished');
            expect(execution.resultsID).to.be.null;
            expect(execution.logs).to.include('No check selected');
        });
    });

    it('reports a scan without error, and stores its empty results', () => {
        startScan({startNode: `${LOCKS}/not-locked`, checks: ['LockSanityCheck']}).then(id => waitForExecution(id)).then(execution => {
            expect(execution.status).to.equal('finished');
            expect(execution.logs.join('\n')).to.contain('No error found');
            expect(execution.resultsID).to.not.be.null;
            getErrors(execution.resultsID).should('be.empty');
            graphql('{ integrity: contentIntegrity { scanResults } }').its('integrity.scanResults').should('include', execution.resultsID);
        });
    });

    it('stores the results of a scan with errors, and lists them', () => {
        scan(LOCKS, ['LockSanityCheck']).then(results => {
            expect(results.resultsId).to.match(/^default_/);
            graphql('{ integrity: contentIntegrity { scanResults } }').then(data => expect(data.integrity.scanResults).to.include(results.resultsId));
            // The summaries carry the date of the scan, its workspace, its path, its status and its number of errors
            graphql('{ integrity: contentIntegrity { summaries: scanResultsSummaries { id startDate workspace scannedPath status errorCount importErrorCount } } }').then(data => {
                const summary = data.integrity.summaries.find((s: { id: string }) => s.id === results.resultsId);
                expect(summary.workspace).to.equal('default');
                expect(summary.scannedPath).to.equal(LOCKS);
                expect(summary.status).to.equal('finished');
                expect(summary.errorCount).to.equal(results.errors.length);
                // No lock error blocks an XML import
                expect(summary.importErrorCount).to.equal(0);
                expect(Date.parse(summary.startDate)).to.be.within(Date.now() - 300000, Date.now() + 1000);
            });
            graphql('query($id: String, $error: String) { integrity: contentIntegrity { results: scanResultsDetails(id: $id) { errorCount totalErrorCount error: errorById(id: $error) { id errorType } } } }',
                {id: results.resultsId, error: results.errors[0].id}).then(data => {
                expect(data.integrity.results.errorCount).to.equal(results.errors.length);
                expect(data.integrity.results.totalErrorCount).to.equal(results.errors.length);
                expect(data.integrity.results.error.errorType).to.equal(results.errors[0].errorType);
            });
        });
    });

    it('filters the errors of scan results', () => {
        scan(LOCKS, ['LockSanityCheck']).then(results => {
            graphql('query($id: String, $filters: [String]) { integrity: contentIntegrity { results: scanResultsDetails(id: $id, filters: $filters) { errorCount totalErrorCount } } }',
                {id: results.resultsId, filters: ['errorType;DELETION_LOCK_ON_I18N']}).then(data => {
                expect(data.integrity.results.errorCount).to.equal(1);
                expect(data.integrity.results.totalErrorCount).to.equal(results.errors.length);
            });
        });
    });

    it('matches any of the values of a column given several times, and every filtered column', () => {
        scan(LOCKS, ['LockSanityCheck']).then(results => {
            const types = [...new Set(results.errors.map(e => e.errorType))];
            expect(types).to.have.length.at.least(2);
            const countOf = (filters: string[]): Cypress.Chainable<number> =>
                graphql('query($id: String, $filters: [String]) { integrity: contentIntegrity { results: scanResultsDetails(id: $id, filters: $filters) { errorCount } } }',
                    {id: results.resultsId, filters}).its('integrity.results.errorCount');
            const expected = results.errors.filter(e => e.errorType === types[0] || e.errorType === types[1]).length;
            countOf([`errorType;${types[0]}`, `errorType;${types[1]}`]).should('equal', expected);
            countOf([`errorType;${types[0]}`, `errorType;${types[1]}`, 'workspace;live']).should('equal', 0);
        });
    });

    it('matches the errors without value of a column with its empty value', () => {
        scan(CONTENTS, ['LockSanityCheck', 'JCRLanguagePropertyCheck']).then(results => {
            const withoutLocale = results.errors.filter(e => !e.locale).length;
            expect(withoutLocale).to.be.at.least(1);
            expect(withoutLocale).to.be.below(results.errors.length);
            const countOf = (filters: string[]): Cypress.Chainable<number> =>
                graphql('query($id: String, $filters: [String]) { integrity: contentIntegrity { results: scanResultsDetails(id: $id, filters: $filters) { errorCount } } }',
                    {id: results.resultsId, filters}).its('integrity.results.errorCount');
            countOf(['locale;']).should('equal', withoutLocale);
            countOf(['locale;', 'locale;en']).should('equal', results.errors.filter(e => !e.locale || e.locale === 'en').length);
            // The empty value is offered with its number of errors
            graphql('query($id: String) { integrity: contentIntegrity { results: scanResultsDetails(id: $id) { possibleValues(names: ["locale"]) { values { name count } } } } }',
                {id: results.resultsId})
                .its('integrity.results.possibleValues.0.values')
                .then((values: { name: string; count: number }[]) => expect(values.find(v => v.name === '')?.count).to.equal(withoutLocale));
        });
    });

    it('pages the errors of scan results', () => {
        scan(LOCKS, ['LockSanityCheck']).then(results => {
            expect(results.errors).to.have.length.at.least(3);
            const page = (offset: number, pageSize: number): Cypress.Chainable<string[]> =>
                graphql('query($id: String, $offset: Int!, $size: Int!) { integrity: contentIntegrity { results: scanResultsDetails(id: $id) { errors(offset: $offset, pageSize: $size) { id } } } }',
                    {id: results.resultsId, offset, size: pageSize}).then(data => data.integrity.results.errors.map((e: { id: string }) => e.id));
            page(0, 2).then(ids => expect(ids).to.deep.equal(results.errors.slice(0, 2).map(e => e.id)));
            page(2, 2).then(ids => expect(ids).to.deep.equal(results.errors.slice(2, 4).map(e => e.id)));
        });
    });

    it('counts the values of the columns, each one ignoring its own filter', () => {
        scan(LOCKS, ['LockSanityCheck']).then(results => {
            const countsByType: Record<string, number> = {};
            results.errors.forEach(e => {
                countsByType[e.errorType] = (countsByType[e.errorType] || 0) + 1;
            });
            graphql('query($id: String, $filters: [String]) { integrity: contentIntegrity { results: scanResultsDetails(id: $id, filters: $filters) { possibleValues(names: ["errorType", "checkName"], withErrorsOnly: true) { name values { name count } } } } }',
                {id: results.resultsId, filters: ['errorType;DELETION_LOCK_ON_I18N']}).then(data => {
                const columns: Record<string, Record<string, number>> = {};
                data.integrity.results.possibleValues.forEach((c: { name: string; values: { name: string; count: number }[] }) => {
                    columns[c.name] = Object.fromEntries(c.values.map(v => [v.name, v.count]));
                });
                // The filter on the error type does not restrict the values offered for the error type
                expect(columns.errorType).to.deep.equal(countsByType);
                expect(columns.checkName).to.deep.equal({LockSanityCheck: 1});
            });
        });
    });

    it('offers the values without errors by default, and requires the paging of the errors', () => {
        scan(LOCKS, ['LockSanityCheck']).then(results => {
            // No error matches the filter: the values offered are the ones without errors, with a count of 0
            const possibleValues = (args: string): Cypress.Chainable<any[]> =>
                graphql(`query($id: String, $filters: [String]) { integrity: contentIntegrity { results: scanResultsDetails(id: $id, filters: $filters) { possibleValues${args} { name values { name count } } } } }`,
                    {id: results.resultsId, filters: ['checkName;NO_SUCH_CHECK']}).then(data => data.integrity.results.possibleValues);
            possibleValues('(names: ["errorType"], withErrorsOnly: true)').should('deep.equal', [{name: 'errorType', values: []}]);
            possibleValues('(names: ["errorType"], withErrorsOnly: false)').then(withoutErrors => {
                expect(withoutErrors[0].values).to.have.length(new Set(results.errors.map(e => e.errorType)).size);
                possibleValues('(names: ["errorType"])').should('deep.equal', withoutErrors);
                possibleValues('(names: ["errorType", "errorType"])').should('deep.equal', withoutErrors);
            });
            possibleValues('').should('deep.equal', []);
            cy.request({
                method: 'POST',
                url: '/modules/graphql',
                auth: rootUser(),
                headers: {Origin: Cypress.config().baseUrl},
                body: {query: 'query($id: String) { integrity: contentIntegrity { results: scanResultsDetails(id: $id) { errors(offset: 0) { id } } } }', variables: {id: results.resultsId}}
            }).its('body.errors').then(errors => {
                expect(errors, 'GraphQL errors').to.have.length(1);
                expect(errors[0].message).to.contain('pageSize').and.not.contain('Internal Server Error');
            });
        });
    });

    it('skips the excluded paths', () => {
        startScan({startNode: LOCKS, checks: ['LockSanityCheck'], excludedPaths: [`${LOCKS}/inconsistent-lock/`]})
            .then(id => waitForExecution(id))
            .then(execution => {
                expect(execution.status).to.equal('finished');
                expect(execution.logs).to.include(`Skipping node ${LOCKS}/inconsistent-lock`);
                getErrors(execution.resultsID).then(errors => {
                    const paths = errors.map(e => e.nodePath);
                    expect(paths.filter(p => p.startsWith(`${LOCKS}/inconsistent-lock`))).to.be.empty;
                    expect(paths).to.include(`${LOCKS}/deletion-lock-on-translation/j:translation_en`);
                });
            });
    });

    it('scans both workspaces', () => {
        scan(LOCKS, ['LockSanityCheck'], 'BOTH').then(results => {
            expect(results.resultsId).to.not.be.null;
            getErrors(results.resultsId).then(errors => expect(errors.map(e => e.workspace)).to.include('default'));
        });
    });

    it('writes the CSV and XLSX reports of every scan in the JCR', () => {
        startScan({startNode: LOCKS, checks: ['LockSanityCheck']}).then(id => waitForExecution(id)).then(execution => {
            expect(execution.status).to.equal('finished');
            expect(execution.reports.map(r => r.extension)).to.have.members(['csv', 'xlsx']);
        });
    });

    it('writes the XLSX report of a scan whose errors block an XML import', () => {
        // The pivot table of the XLSX report opens on these errors: its filter is written in the cache of the pivot table
        startScan({startNode: `${CONTENTS}/jcr-language`, checks: ['JCRLanguagePropertyCheck']}).then(id => waitForExecution(id)).then(execution => {
            expect(execution.status).to.equal('finished');
            expect(execution.reports.map(r => r.extension)).to.have.members(['csv', 'xlsx']);
            graphql('{ integrity: contentIntegrity { summaries: scanResultsSummaries { id importErrorCount } } }').then(data => {
                const summary = data.integrity.summaries.find((s: { id: string }) => s.id === execution.resultsID);
                expect(summary.importErrorCount).to.be.greaterThan(0);
            });
        });
    });

    it('answers for an unknown execution or unknown results', () => {
        readExecution('unknown-execution').then(execution => expect(execution.status).to.equal('Unknown execution ID'));
        graphql('{ integrity: contentIntegrity { results: scanResultsDetails(id: "unknown-results") { errorCount } } }')
            .then(data => expect(data.integrity.results).to.be.null);
    });

    it('returns null when fixing an error which does not exist', () => {
        scan(LOCKS, ['LockSanityCheck']).then(results => {
            graphql('mutation($id: String!) { integrity: contentIntegrity { results: scanResultsDetails(id: $id) { error: fixError(id: "unknown-error") { id } } } }', {id: results.resultsId})
                .then(data => expect(data.integrity.results.error).to.be.null);
        });
    });
});
