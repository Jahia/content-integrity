import {useEffect, useState} from 'react';

/**
 * The results displayed by the results panel, with their page, the node whose errors are displayed beside the table and
 * the nodes collapsed in the tree. The results chosen are displayed while ids, the stored results, still holds them: after
 * a deletion, no results are displayed until a scan is chosen. A scan that just ended, requestedResultsId, is displayed
 * once ids holds it, then onRequestConsumed is called. When the page opens or is reloaded, no results are displayed until
 * a scan is chosen.
 */
export const useResultsSelection = (ids, requestedResultsId, onRequestConsumed) => {
    const [chosenId, setChosenId] = useState(null);
    const [page, setPage] = useState(1);
    // The node whose errors are displayed beside the table, and the error of the clicked row
    const [selection, setSelection] = useState(null);
    // The nodes whose errors are hidden in the tree: all are expanded by default
    const [collapsed, setCollapsed] = useState(new Set());

    // Other results start from their first page, with no node selected and every node expanded
    const chooseResults = id => {
        if (id !== chosenId) {
            setChosenId(id);
            setPage(1);
            setSelection(null);
            setCollapsed(new Set());
        }
    };

    if (requestedResultsId && ids.includes(requestedResultsId)) {
        chooseResults(requestedResultsId);
    }

    useEffect(() => {
        if (requestedResultsId && requestedResultsId === chosenId) {
            onRequestConsumed();
        }
    }, [requestedResultsId, chosenId, onRequestConsumed]);

    const toggleNode = key => setCollapsed(prev => {
        const next = new Set(prev);
        if (next.has(key)) {
            next.delete(key);
        } else {
            next.add(key);
        }

        return next;
    });

    return {
        resultsId: ids.includes(chosenId) ? chosenId : null,
        chooseResults,
        page,
        setPage,
        selection,
        setSelection,
        collapsed,
        toggleNode
    };
};
