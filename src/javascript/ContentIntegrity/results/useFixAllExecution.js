import {useCallback, useEffect, useRef, useState} from 'react';
import {useApolloClient} from '@apollo/client';
import {FIX_ALL_PROGRESS_FIELDS, GET_FIX_ALL_EXECUTION, START_FIX_ALL} from '../ContentIntegrity.gql';
import {subscribe} from '../common/subscription';

const RUNNING = 'running';
const FINISHED = 'finished';
const POLL_INTERVAL_MS = 1500;
const SUBSCRIPTION = `subscription ContentIntegrityFixAllSubscription($id: String!) {
    contentIntegrityFixAll(id: $id) {
        ${FIX_ALL_PROGRESS_FIELDS}
    }
}`;

const dataOf = ({data, errors}) => {
    if (errors?.length) {
        throw new Error(errors.map(e => e.message).join(', '));
    }

    return data;
};

/**
 * Runs the fix of all the errors of the results in the background, and tracks its progress: the number of errors
 * processed so far, out of the number of errors matching the filters. On mount it attaches to the fix which runs on
 * the results, if any, since a fix all outlives the page and the change of the filters.
 * The fix is followed through the GraphQL subscription contentIntegrityFixAll. When the WebSocket connection fails, for
 * example behind a proxy which does not let it through, it is polled instead.
 * onOver(result) receives the outcome of the fix, as returned by fixAllErrors, once it is finished.
 */
export const useFixAllExecution = (resultsId, onOver) => {
    const client = useApolloClient();
    const [progress, setProgress] = useState(null);
    const [error, setError] = useState(null);
    const [isStarting, setStarting] = useState(false);
    const timer = useRef(null);
    const unsubscribe = useRef(null);
    const mounted = useRef(true);
    const onOverRef = useRef(onOver);
    useEffect(() => {
        onOverRef.current = onOver;
    }, [onOver]);
    // Other results start with no progress and no error
    const [trackedResultsId, setTrackedResultsId] = useState(resultsId);
    if (resultsId !== trackedResultsId) {
        setTrackedResultsId(resultsId);
        setProgress(null);
        setError(null);
    }

    const stopFollowing = useCallback(() => {
        if (timer.current) {
            clearTimeout(timer.current);
            timer.current = null;
        }

        if (unsubscribe.current) {
            unsubscribe.current();
            unsubscribe.current = null;
        }
    }, []);

    // Each event of the subscription, and each answer of the query: the fix is over once it is not running anymore
    const onProgress = useCallback(current => {
        if (!mounted.current || !current) {
            return;
        }

        if (current.status === RUNNING) {
            setProgress(current);
            return;
        }

        stopFollowing();
        setProgress(null);
        if (current.status === FINISHED) {
            onOverRef.current(current.result);
        } else {
            setError(current.error || current.status);
        }
    }, [stopFollowing]);

    const poll = useCallback(id => {
        const next = () => {
            stopFollowing();
            client.query({query: GET_FIX_ALL_EXECUTION, variables: {id}, fetchPolicy: 'no-cache'})
                .then(dataOf)
                .then(data => {
                    const current = data?.integrity?.fixAll;
                    onProgress(current);
                    if (current?.status === RUNNING && mounted.current) {
                        timer.current = setTimeout(next, POLL_INTERVAL_MS);
                    }
                })
                .catch(e => mounted.current && setError(e.message));
        };

        next();
    }, [client, stopFollowing, onProgress]);

    const follow = useCallback(id => {
        stopFollowing();
        unsubscribe.current = subscribe({query: SUBSCRIPTION, field: 'contentIntegrityFixAll', variables: {id}}, {
            onEvent: onProgress,
            onComplete: () => {
                unsubscribe.current = null;
            },
            onError: () => {
                unsubscribe.current = null;
                if (mounted.current) {
                    poll(id);
                }
            }
        });
    }, [stopFollowing, onProgress, poll]);

    useEffect(() => {
        mounted.current = true;
        client.query({query: GET_FIX_ALL_EXECUTION, variables: {resultsID: resultsId}, fetchPolicy: 'no-cache'})
            .then(dataOf)
            .then(data => {
                const running = data?.integrity?.fixAll;
                if (mounted.current && running?.status === RUNNING) {
                    setProgress(running);
                    follow(running.id);
                }
            })
            .catch(e => console.error('Impossible to read the fix of all the errors which runs', e));

        return () => {
            mounted.current = false;
            stopFollowing();
        };
    }, [client, resultsId, follow, stopFollowing]);

    /**
     * @param filters the filters of the errors to fix
     * @return a promise resolved once the fix is started, or rejected with the reason why it is refused
     */
    const start = useCallback(filters => {
        setStarting(true);
        setError(null);
        return client.mutate({mutation: START_FIX_ALL, variables: {resultsID: resultsId, filters}, fetchPolicy: 'no-cache'})
            .then(dataOf)
            .then(data => {
                const id = data?.integrity?.results?.fixAllID;
                if (!id) {
                    throw new Error('The results do not exist anymore');
                }

                if (mounted.current) {
                    // Displayed at once, until the first event of the subscription
                    setProgress({id, status: RUNNING, processed: 0, total: null, fixed: 0, failed: 0, skipped: 0});
                    follow(id);
                }
            })
            .catch(e => {
                if (mounted.current) {
                    setError(e.message);
                }

                throw e;
            })
            .finally(() => mounted.current && setStarting(false));
    }, [client, resultsId, follow]);

    return {start, progress, isRunning: Boolean(progress), isStarting, error};
};
