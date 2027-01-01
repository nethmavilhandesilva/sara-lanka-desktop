// Loaded before the web app, only in the desktop version.
(() => {
    // The screens print a bill by calling print() on a hidden iframe. Here the bill goes to the
    // desktop printer setting instead of the print window.
    const sendToPrinter = async (html) => {
        let result;
        try { result = await (await fetch('/desktop/print', { method: 'POST', body: html })).json(); } catch (error) { result = { ok: false, error: error.message }; }
        if (!result.ok) window.alert(`බිල මුද්‍රණය නොවීය. මුද්‍රකය පරීක්ෂා කර, "මුද්‍රණය කළ" ලැයිස්තුවෙන් බිල නැවත මුද්‍රණය කරන්න.\n\nThe bill was saved but not printed on paper. Check the printer, then print it again from the printed list.\n\n${result.error || ''}`);
    };
    const appendChild = Node.prototype.appendChild;
    Node.prototype.appendChild = function (node) {
        const added = appendChild.call(this, node);
        if (node instanceof HTMLIFrameElement && !node.src && !node.srcdoc && node.contentWindow) {
            const frame = node.contentWindow;
            frame.print = () => {
                const html = `<!DOCTYPE html>${frame.document.documentElement.outerHTML}`;
                sendToPrinter(html).finally(() => frame.onafterprint?.());
            };
        }
        return added;
    };

    for (const name of ['alert', 'confirm']) {
        const original = window[name].bind(window);
        window[name] = (message) => {
            const answer = original(message);
            fetch('/desktop/refocus', { method: 'POST' }).catch(() => { });
            return answer;
        };
    }
})();
