import React, {useCallback, useEffect, useRef, useState} from 'react';
import {useQuery} from '@apollo/client';
import {useTranslation} from 'react-i18next';
import {Add, Button, Cancel, Chip, Header, Reload, Typography} from '@jahia/moonstone';
import {PageLayout} from './common/PageLayout';
import {NewScanDialog} from './scan/NewScanDialog';
import {CurrentScanCard} from './scan/CurrentScanCard';
import {RUNNING, useScanExecution} from './scan/useScanExecution';
import {ResultsPanel} from './results/ResultsPanel';
import {GET_MODULE_VERSION} from './ContentIntegrity.gql';
import styles from './ContentIntegrity.scss';

/*
 * One page, no tabs: the results are the main content, a scan is configured in a dialog opened from
 * the header, and a scan which runs is followed in a card above the results.
 */
export const ContentIntegrityAdmin = () => {
    const {t} = useTranslation('content-integrity');
    const {data, loading: versionLoading, error: versionError} = useQuery(GET_MODULE_VERSION);
    const moduleVersion = data?.integrity?.moduleVersion;
    // A version which cannot be read, or which the manifest lacks, is told in the chip, and the reason reaches the console
    useEffect(() => {
        if (versionError) console.error('The version of the module cannot be read', versionError);
    }, [versionError]);
    const {execution, isRunning, isStarting, isStopping, error, start, stop} = useScanExecution();
    const [isDialogOpen, setDialogOpen] = useState(false);
    const [requestedResultsId, setRequestedResultsId] = useState(null);
    const [refreshCount, setRefreshCount] = useState(0);
    const [reloadCount, setReloadCount] = useState(0);

    // When the followed scan ends, display its results. A scan which stored none (failed, or no check
    // selected) still refreshes the results card, so that it never shows a state older than the scan.
    const previousStatus = useRef(execution.status);
    useEffect(() => {
        if (previousStatus.current === RUNNING && execution.status !== RUNNING) {
            if (execution.resultsID) {
                setRequestedResultsId(execution.resultsID);
            } else {
                setRefreshCount(c => c + 1);
            }
        }

        previousStatus.current = execution.status;
    }, [execution.status, execution.resultsID]);

    const openDialog = useCallback(() => setDialogOpen(true), []);
    const closeDialog = useCallback(() => setDialogOpen(false), []);
    const clearRequest = useCallback(() => setRequestedResultsId(null), []);
    const reload = useCallback(() => setReloadCount(c => c + 1), []);
    const locked = isRunning || isStarting;

    return (
        <PageLayout
            header={(
                <Header title={t('label.settings.title')}
                        status={!versionLoading && <Chip label={moduleVersion || t('label.settings.unknownVersion')}/>}
                        contentType={t('label.contentIntegrity.description')}
                        mainActions={(
                            <>
                                <Button label={t('label.results.refresh')}
                                        icon={<Reload/>}
                                        variant="ghost"
                                        size="big"
                                        onClick={reload}/>
                                {isRunning && (
                                    <Button label={t(isStopping ? 'label.scan.stopping' : 'label.scan.stop')}
                                            icon={<Cancel/>}
                                            color="danger"
                                            variant="outlined"
                                            size="big"
                                            isLoading={isStopping}
                                            isDisabled={isStopping}
                                            onClick={stop}/>
                                )}
                                <Button label={t('label.scan.newScan')}
                                        icon={<Add/>}
                                        color="accent"
                                        size="big"
                                        isLoading={isStarting}
                                        isDisabled={locked}
                                        onClick={openDialog}/>
                            </>
                        )}/>
            )}
            content={(
                <div className={styles.root}>
                    <div className={styles.panel}>
                        {isRunning && <CurrentScanCard execution={execution} isStopping={isStopping}/>}
                        {error && <Typography className={styles.error} role="alert">{error}</Typography>}
                        {/* Refresh clears the results, without reloading the menu and the header: the list of the scans is read
                            again, and no results are displayed until a scan is chosen, as when the page opens. The deletion
                            of results does the same */}
                        <ResultsPanel key={reloadCount}
                                      requestedResultsId={requestedResultsId}
                                      refreshCount={refreshCount}
                                      isScanLocked={locked}
                                      onRequestConsumed={clearRequest}
                                      onResultsDeleted={reload}
                                      onNewScan={openDialog}/>
                    </div>
                    <NewScanDialog isOpen={isDialogOpen}
                                   onClose={closeDialog}
                                   onRun={params => {
                                       setDialogOpen(false);
                                       start(params);
                                   }}/>
                </div>
            )}
        />
    );
};
