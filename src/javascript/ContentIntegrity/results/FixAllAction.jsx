import React, {useState} from 'react';
import PropTypes from 'prop-types';
import {useTranslation} from 'react-i18next';
import {Build, Button, Typography} from '@jahia/moonstone';
import {ConfirmDialog} from '../common/ConfirmDialog';
import {FixOutcomeDialog} from './FixOutcomeDialog';
import {useFixAllExecution} from './useFixAllExecution';
import styles from '../ContentIntegrity.module.scss';

/**
 * Fixes all the errors matching the active filters, each with the fix of the check which has detected it. A fix can
 * remove content, so the administrator confirms first, once they have ticked that the data are going to be altered. The fix
 * runs in the background: its progress is displayed next to the button, as the number of errors processed out of the
 * number of errors to fix. The outcome is displayed in a dialog, which tells why errors are skipped or not fixed, and is
 * passed to onFixed, which tags the errors not fixed.
 */
export const FixAllAction = ({resultsId, filterArgs, errorCount, onFixed}) => {
    const {t} = useTranslation('content-integrity');
    const [isConfirming, setConfirming] = useState(false);
    const [outcome, setOutcome] = useState(null);
    const {start, progress, isRunning, isStarting, error} = useFixAllExecution(resultsId, result => {
        // The errors already fixed are skipped as well
        const skipped = [{reason: 'ALREADY_FIXED', count: result.alreadyFixed}, ...result.skippedReasons];
        setOutcome({fixed: result.fixed, skipped, failures: result.failures});
        onFixed(result);
    });

    const fixAll = () => {
        setOutcome(null);
        start(filterArgs)
            .then(() => setConfirming(false))
            .catch(() => setConfirming(false));
    };

    const total = progress?.total ?? errorCount;

    return (
        <div className={styles.fixAll}>
            {error && <Typography variant="caption" className={styles.error} role="alert">{error}</Typography>}
            {isRunning && (
                <div className={styles.fixAllProgress} data-fix-all-progress>
                    <progress max={total || 1}
                              value={progress.processed}
                              aria-label={t('label.fixAll.progressLabel')}/>
                    <Typography variant="caption">
                        {t('label.fixAll.progress', {processed: progress.processed, total, fixed: progress.fixed, failed: progress.failed, skipped: progress.skipped})}
                    </Typography>
                </div>
            )}
            <Button label={t('label.fixAll.button')}
                    icon={<Build/>}
                    size="big"
                    color="danger"
                    isLoading={isStarting || isRunning}
                    isDisabled={errorCount === 0 || isStarting || isRunning}
                    onClick={() => setConfirming(true)}/>
            <ConfirmDialog isOpen={isConfirming}
                           title={t('label.fixAll.title')}
                           confirmLabel={t('label.fixAll.confirm', {count: errorCount})}
                           icon={<Build/>}
                           isPending={isStarting}
                           onConfirm={fixAll}
                           onClose={() => setConfirming(false)}
                           requiresAcknowledgement
            >
                <Typography>{t('label.fixAll.description', {count: errorCount})}</Typography>
                <Typography className={styles.helper}>{t('label.fixAll.warning')}</Typography>
            </ConfirmDialog>
            <FixOutcomeDialog outcome={outcome} onClose={() => setOutcome(null)}/>
        </div>
    );
};

FixAllAction.propTypes = {
    resultsId: PropTypes.string.isRequired,
    filterArgs: PropTypes.arrayOf(PropTypes.string).isRequired,
    errorCount: PropTypes.number.isRequired,
    onFixed: PropTypes.func.isRequired
};
