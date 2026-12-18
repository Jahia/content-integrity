import React, {useEffect, useRef, useState} from 'react';
import PropTypes from 'prop-types';
import {Typography} from '@jahia/moonstone';
import {Card} from './Card';
import styles from '../ContentIntegrity.module.scss';

// useId needs React 18, and Jahia 8.1 shares React 16
let dialogCount = 0;

const FOCUSABLE = 'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

/**
 * Modal dialog built on Moonstone primitives. Moonstone, as shared by Jahia 8.1 and 8.2,
 * ships no Modal component. It has no close button of its own: its actions hold the one that closes
 * it, such as Cancel or Close, and Escape or a click outside of it closes it too. Focus is trapped
 * inside it while open and restored to the trigger on close.
 */
export const Dialog = ({isOpen, title, onClose, actions, children, size}) => {
    const backdropRef = useRef(null);
    const dialogRef = useRef(null);
    const [titleId] = useState(() => {
        dialogCount += 1;
        return `ci-dialog-title-${dialogCount}`;
    });

    const onCloseRef = useRef(onClose);
    useEffect(() => {
        onCloseRef.current = onClose;
    }, [onClose]);

    useEffect(() => {
        if (!isOpen) {
            return undefined;
        }

        const previouslyFocused = document.activeElement;
        const first = dialogRef.current?.querySelector(FOCUSABLE);
        first?.focus();

        const onKeyDown = event => {
            // With stacked dialogs (a check configuration opened from the new scan dialog), only the
            // last one opened handles the keyboard.
            const dialogs = document.querySelectorAll('[role=dialog]');
            if (dialogs[dialogs.length - 1] !== dialogRef.current) {
                return;
            }

            if (event.key === 'Escape') {
                event.stopPropagation();
                onCloseRef.current();
                return;
            }

            if (event.key === 'Tab' && dialogRef.current) {
                const focusables = [...dialogRef.current.querySelectorAll(FOCUSABLE)];
                if (focusables.length === 0) {
                    return;
                }

                const firstEl = focusables[0];
                const lastEl = focusables[focusables.length - 1];
                if (event.shiftKey && document.activeElement === firstEl) {
                    event.preventDefault();
                    lastEl.focus();
                } else if (!event.shiftKey && document.activeElement === lastEl) {
                    event.preventDefault();
                    firstEl.focus();
                }
            }
        };

        // A press on the backdrop, outside of the dialog, closes it
        const onMouseDown = event => {
            if (event.target === backdropRef.current) {
                onCloseRef.current();
            }
        };

        document.addEventListener('keydown', onKeyDown);
        document.addEventListener('mousedown', onMouseDown);
        return () => {
            document.removeEventListener('keydown', onKeyDown);
            document.removeEventListener('mousedown', onMouseDown);
            previouslyFocused?.focus?.();
        };
    }, [isOpen]);

    if (!isOpen) {
        return null;
    }

    return (
        <div ref={backdropRef} className={styles.dialogBackdrop}>
            <div ref={dialogRef} // NOSONAR
                 className={[styles.dialog, size === 'large' && styles.dialogLarge, size === 'xlarge' && styles.dialogXLarge].filter(Boolean).join(' ')}
                 // A modal <dialog> makes inert the menus of Moonstone, which it renders in the body
                 // oxlint-disable-next-line jsx-a11y/prefer-tag-over-role
                 role="dialog"
                 aria-modal="true"
                 aria-labelledby={titleId}
            >
                <Card className={styles.dialogPaper}>
                    <div className={styles.dialogHeader}>
                        <Typography id={titleId} variant="heading" weight="bold">{title}</Typography>
                    </div>
                    <div className={styles.dialogBody}>{children}</div>
                    {actions && <div className={styles.dialogActions}>{actions}</div>}
                </Card>
            </div>
        </div>
    );
};

Dialog.propTypes = {
    isOpen: PropTypes.bool.isRequired,
    title: PropTypes.string.isRequired,
    onClose: PropTypes.func.isRequired,
    actions: PropTypes.node,
    children: PropTypes.node,
    size: PropTypes.oneOf(['default', 'large', 'xlarge'])
};
