import {subscribe} from '../common/subscription';

const QUERY = `subscription ContentIntegrityScanSubscription($id: String!) {
    contentIntegrityScan(id: $id) {
        id
        status
        startDate
        resultsID
        logs
    }
}`;

/**
 * Follows a scan through the subscription contentIntegrityScan:
 * - onEvent(progress) receives each event of the subscription;
 * - onComplete() is called when the server ends the subscription, after the event of the end of the scan;
 * - onError(error) is called when the connection fails or the server refuses the subscription.
 * Returns the function which stops following the scan.
 */
export const subscribeToScan = (id, handlers) => subscribe({query: QUERY, field: 'contentIntegrityScan', variables: {id}}, handlers);
