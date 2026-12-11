import {
    createTestSite,
    deleteTestSite,
    expectError,
    expectExtraInfo,
    expectFixFails,
    expectNoError,
    expectNoFix,
    fixError,
    fixFromTwoScans,
    graphql,
    rootUser,
    runFixture,
    scan,
    ScanResults
} from '../../support/integrity';

const SITE = 'ciPropertyDefinitionsCheck';
const ROOT = `/sites/${SITE}/contents/property-definitions`;
const MOUNT_POINT = '/mounts/ci-tests-validation';
const CHECKS = ['PropertyDefinitionsSanityCheck'];
const MISSING_MANDATORY = `${ROOT}/missing-mandatory`;
const INVALID_VALUES = `${ROOT}/invalid-values`;
// ciTestChoices holds first, not-a-choice and second, and only accepts first and second
const INVALID_CHOICES = `${ROOT}/invalid-choices`;
// ciTestBlocks holds the number 6, for a string definition which accepts '3', '6' and '9'
const CONVERTIBLE_VALUE = `${ROOT}/convertible-value`;
// The English translation node of this jnt:frame holds width, which is not internationalized
const NON_I18N_IN_TRANSLATION = `${ROOT}/non-i18n-in-translation`;

const readFixValues = (resultsId: string, errorId: string): Cypress.Chainable<Record<string, unknown>> =>
    graphql('query($r: String, $id: String!) { integrity: contentIntegrity { results: scanResultsDetails(id: $r) { error: errorById(id: $id) { fixValues { name type multiple choices defaultValues description } } } } }',
        {r: resultsId, id: errorId}).then(data => data.integrity.results.error.fixValues);

describe('PropertyDefinitionsSanityCheck', () => {
    let results: ScanResults;

    before(() => {
        createTestSite(SITE);
        runFixture('checks/PropertyDefinitionsSanityCheck.groovy', {SITEKEY: SITE});
        scan(ROOT, CHECKS).then(r => {
            results = r;
        });
    });

    after(() => {
        runFixture('checks/PropertyDefinitionsSanityCheck-cleanup.groovy', {SITEKEY: SITE});
        deleteTestSite(SITE);
    });

    describe('Detection', () => {
        it('detects EMPTY_MANDATORY_PROPERTY on a node without its mandatory property', () => {
            const error = expectError(results, 'EMPTY_MANDATORY_PROPERTY', MISSING_MANDATORY);
            expectExtraInfo(error, 'property-name', 'width');
            expectExtraInfo(error, 'declaring-type', 'jnt:frame');
        });

        it('does not report the versioning properties, which Jahia 8.2.4 and later do not write', () => {
            const versioning = results.errors.filter(e => e.errorType === 'EMPTY_MANDATORY_PROPERTY' &&
                e.extraInfos.some(info => info.label === 'declaring-type' && ['mix:versionable', 'mix:simpleVersionable'].includes(info.value)));
            expect(versioning, JSON.stringify(versioning.map(e => e.nodePath))).to.have.length(0);
        });

        it('detects INVALID_VALUE_TYPE on a value whose type is not the type of the definition', () => {
            const error = expectError(results, 'INVALID_VALUE_TYPE', INVALID_VALUES);
            expectExtraInfo(error, 'property-name', 'ciTestNumber');
            expectExtraInfo(error, 'value-type', 'String');
            expectExtraInfo(error, 'expected-value-type', 'Long');
        });

        it('detects INVALID_MULTI_VALUE_STATUS on a single value for a multiple property', () => {
            expectExtraInfo(expectError(results, 'INVALID_MULTI_VALUE_STATUS', INVALID_VALUES), 'property-name', 'ciTestList');
        });

        it('detects INVALID_VALUE_CONSTRAINT on a value out of the choice list', () => {
            const error = expectError(results, 'INVALID_VALUE_CONSTRAINT', INVALID_VALUES);
            expectExtraInfo(error, 'property-name', 'ciTestChoice');
            expectExtraInfo(error, 'invalid-value', 'not-a-choice');
        });

        it('detects UNDECLARED_PROPERTY on a property which is not declared anymore', () => {
            expectExtraInfo(expectError(results, 'UNDECLARED_PROPERTY', INVALID_VALUES), 'property-name', 'ciTestRemoved');
        });

        it('detects UNDECLARED_PROPERTY on a property which is not internationalized, written in a translation node', () => {
            const error = results.errors.find(e => e.errorType === 'UNDECLARED_PROPERTY' && e.nodePath === NON_I18N_IN_TRANSLATION);
            expect(error, `UNDECLARED_PROPERTY on ${NON_I18N_IN_TRANSLATION}`).to.not.be.undefined;
            expect(error.locale).to.equal('en');
            expectExtraInfo(error, 'property-name', 'width');
            expectNoError(results, 'FRAMEWORK_ERROR', NON_I18N_IN_TRANSLATION);
        });

        // A property without definition is reported once, by this check: the check of the references skips it
        it('does not report a framework error for the properties without definition when the references are checked', () => {
            scan(ROOT, [...CHECKS, 'ReferencesSanityCheck']).then(r => {
                expectError(r, 'UNDECLARED_PROPERTY', INVALID_VALUES);
                expectNoError(r, 'FRAMEWORK_ERROR', INVALID_VALUES);
            });
        });

        it('detects INVALID_NODE_VALIDATION on a node refused by its validator', () => {
            scan(MOUNT_POINT, CHECKS).then(r => {
                expectExtraInfo(expectError(r, 'INVALID_NODE_VALIDATION', MOUNT_POINT), 'property-name', 'rootPath');
            });
        });
    });

    describe('Fix', () => {
        it('fixes UNDECLARED_PROPERTY by removing the property', () => {
            // Fixed from the first results, then from the second ones, where it is already fixed
            fixFromTwoScans(ROOT, CHECKS, 'EDIT', 'UNDECLARED_PROPERTY', INVALID_VALUES);
        });

        it('fixes UNDECLARED_PROPERTY in a translation node by removing it from the translation only', () => {
            fixFromTwoScans(ROOT, CHECKS, 'EDIT', 'UNDECLARED_PROPERTY', NON_I18N_IN_TRANSLATION);
            graphql(`{ jcr { nodeByPath(path: "${NON_I18N_IN_TRANSLATION}") { property(name: "width") { value } } } }`)
                .its('jcr.nodeByPath.property.value').should('equal', '640');
        });

        it('provides no fix for INVALID_MULTI_VALUE_STATUS, whose right value can\'t be guessed', () => {
            expectNoFix(ROOT, CHECKS, 'EDIT', 'INVALID_MULTI_VALUE_STATUS', INVALID_VALUES);
        });

        it('does not fix INVALID_VALUE_TYPE when the value can\'t be converted to the type of the definition', () => {
            expectFixFails(ROOT, CHECKS, 'EDIT', 'INVALID_VALUE_TYPE', INVALID_VALUES);
        });

        it('fixes INVALID_VALUE_TYPE by converting a value which keeps its text, the number 6 for a string definition', () => {
            scan(ROOT, CHECKS).then(results => {
                const error = expectError(results, 'INVALID_VALUE_TYPE', CONVERTIBLE_VALUE);
                expectExtraInfo(error, 'value-type', 'Long');
                expectExtraInfo(error, 'expected-value-type', 'String');
            });
            fixFromTwoScans(ROOT, CHECKS, 'EDIT', 'INVALID_VALUE_TYPE', CONVERTIBLE_VALUE);
        });

        it('does not fix INVALID_VALUE_CONSTRAINT without value, when the definition has no default value', () => {
            expectFixFails(ROOT, CHECKS, 'EDIT', 'INVALID_VALUE_CONSTRAINT', INVALID_VALUES);
        });

        it('provides no fix for INVALID_NODE_VALIDATION', () => {
            expectNoFix(MOUNT_POINT, CHECKS, 'EDIT', 'INVALID_NODE_VALIDATION', MOUNT_POINT);
        });

        it('does not fix EMPTY_MANDATORY_PROPERTY without value, when the definition has no default value', () => {
            expectFixFails(ROOT, CHECKS, 'EDIT', 'EMPTY_MANDATORY_PROPERTY', MISSING_MANDATORY);
        });

        it('describes the value to type to fix EMPTY_MANDATORY_PROPERTY', () => {
            scan(ROOT, CHECKS).then(r => {
                const error = expectError(r, 'EMPTY_MANDATORY_PROPERTY', MISSING_MANDATORY);
                expect(error.fixWithValues).to.be.true;
                cy.request({
                    method: 'POST',
                    url: '/modules/graphql',
                    auth: rootUser(),
                    headers: {Origin: Cypress.config().baseUrl},
                    body: {
                        query: 'query($r: String, $id: String) { integrity: contentIntegrity { results: scanResultsDetails(id: $r) { error: errorById(id: $id) { fixValues { name type multiple choices defaultValues } } } } }',
                        variables: {r: r.resultsId, id: error.id}
                    }
                }).then(response => {
                    expect(response.body.data.integrity.results.error.fixValues).to.deep.equal({
                        name: 'width', type: 'Long', multiple: false, choices: [], defaultValues: []
                    });
                });
            });
        });

        it('rejects a value which does not match the type of the property', () => {
            scan(ROOT, CHECKS).then(r => {
                const error = expectError(r, 'EMPTY_MANDATORY_PROPERTY', MISSING_MANDATORY);
                fixError(r.resultsId, error.id, ['not a number']).then(result => {
                    expect(result.fixed).to.be.false;
                    expect(result.message).to.contain('not a number');
                });
                fixError(r.resultsId, error.id, ['  ']).then(result => expect(result.message).to.contain('A value of the property width is required'));
                fixError(r.resultsId, error.id, ['1', '2']).then(result => expect(result.message).to.contain('takes a single value'));
            });
        });

        it('fixes EMPTY_MANDATORY_PROPERTY with a typed value', () => {
            scan(ROOT, CHECKS).then(r => {
                const error = expectError(r, 'EMPTY_MANDATORY_PROPERTY', MISSING_MANDATORY);
                fixError(r.resultsId, error.id, ['640']).then(result => expect(result.fixed, result.message).to.be.true);
            });
            scan(ROOT, CHECKS).then(r => expect(r.errors.filter(e => e.errorType === 'EMPTY_MANDATORY_PROPERTY' && e.nodePath === MISSING_MANDATORY)).to.have.length(0));
        });

        describe('INVALID_VALUE_CONSTRAINT with a chosen value', () => {
            beforeEach(() => runFixture('checks/PropertyDefinitionsSanityCheck.groovy', {SITEKEY: SITE}));

            it('offers the values accepted by the constraints of the definition', () => {
                scan(ROOT, CHECKS).then(r => {
                    const error = expectError(r, 'INVALID_VALUE_CONSTRAINT', INVALID_VALUES);
                    expect(error.fixWithValues).to.be.true;
                    readFixValues(r.resultsId, error.id).then(fixValues => {
                        expect(fixValues).to.deep.include({name: 'ciTestChoice', type: 'String', multiple: false, choices: ['first', 'second'], defaultValues: []});
                        expect(fixValues.description).to.contain('The value not-a-choice of the property ciTestChoice does not match');
                    });
                });
            });

            it('keeps the other values of a multiple property, and leaves the invalid one to choose', () => {
                scan(ROOT, CHECKS).then(r => {
                    const error = expectError(r, 'INVALID_VALUE_CONSTRAINT', INVALID_CHOICES);
                    readFixValues(r.resultsId, error.id).then(fixValues => {
                        expect(fixValues).to.deep.include({name: 'ciTestChoices', multiple: true, choices: ['first', 'second'], defaultValues: ['first', '', 'second']});
                    });
                });
            });

            it('rejects a value which does not match the constraints', () => {
                scan(ROOT, CHECKS).then(r => {
                    fixError(r.resultsId, expectError(r, 'INVALID_VALUE_CONSTRAINT', INVALID_VALUES).id, ['third']).then(result => {
                        expect(result.fixed).to.be.false;
                        expect(result.message).to.contain('The value third does not match the constraints');
                    });
                });
                scan(ROOT, CHECKS).then(r => expectError(r, 'INVALID_VALUE_CONSTRAINT', INVALID_VALUES));
            });

            it('fixes INVALID_VALUE_CONSTRAINT with a chosen value', () => {
                scan(ROOT, CHECKS).then(r => {
                    fixError(r.resultsId, expectError(r, 'INVALID_VALUE_CONSTRAINT', INVALID_VALUES).id, ['second'])
                        .then(result => expect(result.fixed, result.message).to.be.true);
                    fixError(r.resultsId, expectError(r, 'INVALID_VALUE_CONSTRAINT', INVALID_CHOICES).id, ['first', 'second', 'second'])
                        .then(result => expect(result.fixed, result.message).to.be.true);
                });
                scan(ROOT, CHECKS).then(r => expect(r.errors.filter(e => e.errorType === 'INVALID_VALUE_CONSTRAINT')).to.have.length(0));
                graphql(`{ jcr { a: nodeByPath(path: "${INVALID_VALUES}") { property(name: "ciTestChoice") { value } } b: nodeByPath(path: "${INVALID_CHOICES}") { property(name: "ciTestChoices") { values } } } }`)
                    .then(data => {
                        expect(data.jcr.a.property.value).to.equal('second');
                        expect(data.jcr.b.property.values).to.deep.equal(['first', 'second', 'second']);
                    });
            });
        });
    });
});

describe('PropertyDefinitionsSanityCheck on a live translation which is not published anymore', () => {
    const SITE = 'ciPropertyDefinitionsUnpublished';
    const ROOT = `/sites/${SITE}/contents/property-definitions-unpublished`;
    const NODE = `${ROOT}/undeclared-on-unpublished-translation`;
    const CHECKS = ['PropertyDefinitionsSanityCheck'];

    before(() => {
        createTestSite(SITE);
        runFixture('checks/PropertyDefinitionsSanityCheck-unpublished.groovy', {SITEKEY: SITE});
    });

    after(() => deleteTestSite(SITE));

    it('detects UNDECLARED_PROPERTY on a translation which the regular API hides in live', () => {
        scan(ROOT, CHECKS, 'LIVE').then(r => {
            const error = expectError(r, 'UNDECLARED_PROPERTY', NODE);
            expect(error.locale).to.equal('en');
            expectExtraInfo(error, 'property-name', 'j:unpublishedUndeclared');
        });
    });

    it('fixes the error, although getI18N does not return the unpublished translation', () => {
        scan(ROOT, CHECKS, 'LIVE').then(r => {
            fixError(r.resultsId, expectError(r, 'UNDECLARED_PROPERTY', NODE).id).then(result =>
                expect(result.fixed, result.message).to.be.true);
        });
        scan(ROOT, CHECKS, 'LIVE').then(r =>
            expect(r.errors.filter(e => e.errorType === 'UNDECLARED_PROPERTY' && e.nodePath === NODE)).to.have.length(0));
    });
});
