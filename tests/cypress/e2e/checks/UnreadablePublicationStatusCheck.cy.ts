import {createTestSite, deleteTestSite, expectExtraInfo, expectNoError, expectNotFixable, runFixture, scan, ScanResults} from '../../support/integrity';

const SITE = 'ciUnreadableStatusCheck';
const ROOT = `/sites/${SITE}/contents/unreadable-publication-status`;
const CHECKS = ['UnreadablePublicationStatusCheck'];

describe('UnreadablePublicationStatusCheck', () => {
    let results: ScanResults;

    before(() => {
        createTestSite(SITE);
        runFixture('checks/UnreadablePublicationStatusCheck.groovy', {SITEKEY: SITE});
        scan(ROOT, CHECKS, 'LIVE').then(r => {
            results = r;
        });
    });

    after(() => deleteTestSite(SITE));

    it('detects UNREADABLE_PUBLICATION_STATUS on a live translation in a language which is not active on the site, of a node deleted from default', () => {
        expectNotFixable(results, 'UNREADABLE_PUBLICATION_STATUS', `${ROOT}/deleted-in-default`);
        const error = results.errors.find(e => e.errorType === 'UNREADABLE_PUBLICATION_STATUS');
        expect(error.locale).to.equal('de');
        expectExtraInfo(error, 'locale', 'de');
    });

    // The publication service reads in live only the nodes deleted from default: a live node which exists in default and
    // can't be read in a language, as Jahia hides an unpublished translation or a language not active in live, is not an error
    it('does not report a live node which exists in default', () => {
        expectNoError(results, 'UNREADABLE_PUBLICATION_STATUS', `${ROOT}/translated-in-inactive-language`);
    });

    it('does not report the translations in the active languages', () => {
        expectNoError(results, 'UNREADABLE_PUBLICATION_STATUS', `${ROOT}/translated-in-active-language`);
    });
});
