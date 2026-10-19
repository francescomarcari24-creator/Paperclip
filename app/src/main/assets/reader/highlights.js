// Highlights in the offline reader (OfflineReaderScreen). The article is in #pc-article; a
// highlight is a range of its plain text (all its text nodes in order), painted with <mark>.
// The page has no scripts of its own: this is injected with evaluateJavascript.
window.pc = window.pc || (function () {
    var root = document.getElementById('pc-article');

    function fullText() {
        return root.textContent;
    }

    // Offset in the plain text of a point (node, offset) inside the article
    function offsetOf(node, offset) {
        var range = document.createRange();
        range.setStart(root, 0);
        range.setEnd(node, offset);
        return range.toString().length;
    }

    function clearMarks() {
        var marks = root.querySelectorAll('mark.pc-hl');
        for (var i = 0; i < marks.length; i++) {
            var mark = marks[i];
            var parent = mark.parentNode;
            while (mark.firstChild) parent.insertBefore(mark.firstChild, mark);
            parent.removeChild(mark);
        }
        root.normalize();
    }

    // Characters in common at the end of a and at the start of b, compared from the side next
    // to the highlight
    function commonSuffix(a, b) {
        var n = 0;
        while (n < a.length && n < b.length && a[a.length - 1 - n] === b[b.length - 1 - n]) n++;
        return n;
    }

    function commonPrefix(a, b) {
        var n = 0;
        while (n < a.length && n < b.length && a[n] === b[n]) n++;
        return n;
    }

    // Where the highlight is now: its saved offset if the text is still there, otherwise the
    // occurrence of its text whose surroundings match best. -1 if the text is gone.
    function locate(h, text) {
        if (text.substr(h.start, h.text.length) === h.text) return h.start;
        var best = -1, bestScore = -1;
        var at = text.indexOf(h.text);
        while (at !== -1) {
            var before = text.substring(Math.max(0, at - h.prefix.length), at);
            var after = text.substr(at + h.text.length, h.suffix.length);
            var score = commonSuffix(before, h.prefix) + commonPrefix(after, h.suffix);
            if (score > bestScore) {
                best = at;
                bestScore = score;
            }
            at = text.indexOf(h.text, at + 1);
        }
        return best;
    }

    // Wraps the text between start and end in marks, one per text node it touches
    function paint(start, end, h) {
        var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, null);
        var nodes = [];
        var pos = 0, node;
        while ((node = walker.nextNode())) {
            var len = node.data.length;
            if (pos + len > start && pos < end) nodes.push({ node: node, start: pos });
            pos += len;
            if (pos >= end) break;
        }
        nodes.forEach(function (entry) {
            var target = entry.node;
            var from = Math.max(0, start - entry.start);
            var to = Math.min(target.data.length, end - entry.start);
            if (to <= from) return;
            if (from > 0) target = target.splitText(from);
            if (to - from < target.data.length) target.splitText(to - from);
            // Only whitespace between block elements: a mark there would show as a stray block
            if (!target.data.trim() && target.parentNode && /^(UL|OL|TABLE|TBODY|TR)$/.test(target.parentNode.nodeName)) return;
            var mark = document.createElement('mark');
            mark.className = 'pc-hl' + (h.note ? ' pc-note' : '');
            mark.setAttribute('data-id', h.id);
            mark.style.backgroundColor = h.color;
            target.parentNode.insertBefore(mark, target);
            mark.appendChild(target);
        });
    }

    // Paints the highlights; returns how many could not be found in the text
    function apply(highlights) {
        clearMarks();
        var text = fullText();
        var missing = 0;
        highlights.forEach(function (h) {
            var at = locate(h, text);
            if (at < 0) {
                missing++;
                return;
            }
            paint(at, at + h.text.length, h);
        });
        return missing;
    }

    // The selected text as a new highlight, or null when nothing in the article is selected
    function selection() {
        var sel = window.getSelection();
        if (!sel || sel.rangeCount === 0 || sel.isCollapsed) return null;
        var range = sel.getRangeAt(0);
        if (!root.contains(range.startContainer) || !root.contains(range.endContainer)) return null;
        var text = fullText();
        var start = offsetOf(range.startContainer, range.startOffset);
        var end = offsetOf(range.endContainer, range.endOffset);
        // Leading and trailing blanks are not part of what the user meant to mark
        while (start < end && /\s/.test(text[start])) start++;
        while (end > start && /\s/.test(text[end - 1])) end--;
        if (end <= start) return null;
        var ctx = %CONTEXT%;
        return JSON.stringify({
            text: text.substring(start, end),
            start: start,
            prefix: text.substring(Math.max(0, start - ctx), start),
            suffix: text.substring(end, end + ctx)
        });
    }

    function clearSelection() {
        var sel = window.getSelection();
        if (sel) sel.removeAllRanges();
    }

    function scrollToHighlight(id) {
        var mark = root.querySelector('mark.pc-hl[data-id="' + id + '"]');
        if (mark) mark.scrollIntoView({ block: 'center' });
        return !!mark;
    }

    // A tap on a highlight opens it in the app instead of following a link around it
    document.addEventListener('click', function (event) {
        var mark = event.target.closest && event.target.closest('mark.pc-hl');
        if (!mark) return;
        event.preventDefault();
        event.stopPropagation();
        location.href = 'paperclip-highlight:' + mark.getAttribute('data-id');
    }, true);

    return { apply: apply, selection: selection, clearSelection: clearSelection, scrollTo: scrollToHighlight };
})();
