import {visitAdmin} from '../../support/adminPage';
import {graphql} from '../../support/integrity';

describe('Version of the module', () => {
    it('displays the version of the module in a chip of the administration page header', () => {
        graphql('{ integrity: contentIntegrity { moduleVersion } }').then(data => {
            visitAdmin();
            cy.contains('.moonstone-chip', data.integrity.moduleVersion).should('be.visible');
        });
    });
});
