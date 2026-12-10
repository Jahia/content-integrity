import {visitAdmin} from '../../support/adminPage';
import {graphql} from '../../support/integrity';

describe('Version of the module', () => {
    it('displays the version of the module in a chip of the administration page header', () => {
        graphql('{ integrity: contentIntegrity { moduleVersion } }').then(data => {
            // The value comes from the manifest of the deployed bundle, not from the page: its shape is checked
            // first, so that the assertion of the chip does not compare the field with itself
            expect(data.integrity.moduleVersion, 'The version of the deployed module').to.match(/^\d+\.\d+\.\d+/);
            visitAdmin();
            cy.contains('.moonstone-chip', data.integrity.moduleVersion).should('be.visible');
        });
    });
});
