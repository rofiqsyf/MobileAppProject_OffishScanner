/**
 * Offish Offline OMML -> W3C MathML Engine (Pure JS, Zero Dependencies)
 * Converts Microsoft Word Office Math Markup Language (<m:oMath>, <m:oMathPara>)
 * directly into crisp native Chromium MathML (<math>) inside WebView.
 *
 * Inspired by Microsoft's omml2mathml.xsl specification & scienceai/omml2mathml.
 */
(function(global) {
    'use strict';

    const MATH_NS = 'http://www.w3.org/1998/Math/MathML';

    function localName(node) {
        if (!node) return '';
        return node.localName || (node.nodeName ? node.nodeName.split(':').pop() : '');
    }

    function childByName(parent, name) {
        if (!parent || !parent.childNodes) return null;
        for (let i = 0; i < parent.childNodes.length; i++) {
            const ch = parent.childNodes[i];
            if (ch.nodeType === 1 && localName(ch) === name) return ch;
        }
        return null;
    }

    function childrenByName(parent, name) {
        const out = [];
        if (!parent || !parent.childNodes) return out;
        for (let i = 0; i < parent.childNodes.length; i++) {
            const ch = parent.childNodes[i];
            if (ch.nodeType === 1 && localName(ch) === name) out.push(ch);
        }
        return out;
    }

    function getAttrVal(el, attrName) {
        if (!el || !el.attributes) return null;
        for (let i = 0; i < el.attributes.length; i++) {
            const a = el.attributes[i];
            const ln = a.localName || a.name.split(':').pop();
            if (ln === attrName) return a.value;
        }
        return null;
    }

    function mk(tag, text) {
        const el = document.createElementNS(MATH_NS, tag);
        if (text !== undefined && text !== null) el.textContent = text;
        return el;
    }

    function wrapRow(nodes) {
        if (nodes.length === 0) return mk('mrow');
        if (nodes.length === 1) return nodes[0];
        const row = mk('mrow');
        for (const n of nodes) row.appendChild(n);
        return row;
    }

    const OPERATOR_CHARS = new Set([
        '+', '-', '−', '=', '≠', '≈', '≤', '≥', '<', '>', '×', '·', '÷',
        '±', '∓', '→', '←', '↔', '⇒', '⇔', '∈', '∉', '⊂', '⊃', '∪', '∩',
        '∞', '∂', '∇', '∑', '∏', '∫', '∬', '∭', '∮', '(', ')', '[', ']',
        '{', '}', '|', '‖', ',', ';', ':', '!', '∝', '≡', '⊥', '∥', '∀', '∃'
    ]);

    function tokenizeRunText(text, isNormalText) {
        if (isNormalText) {
            return [mk('mtext', text)];
        }
        const nodes = [];
        let buf = '';
        let bufKind = '';

        function flush() {
            if (!buf) return;
            if (bufKind === 'num') nodes.push(mk('mn', buf));
            else if (bufKind === 'op') nodes.push(mk('mo', buf));
            else nodes.push(mk('mi', buf));
            buf = '';
            bufKind = '';
        }

        for (let i = 0; i < text.length; i++) {
            const ch = text[i];
            if (ch === ' ' || ch === '\u00A0') {
                flush();
                continue;
            }
            const kind = /[0-9.]/.test(ch) ? 'num' : (OPERATOR_CHARS.has(ch) ? 'op' : 'id');
            if (kind === 'op') {
                flush();
                nodes.push(mk('mo', ch));
            } else if (kind !== bufKind) {
                flush();
                buf = ch;
                bufKind = kind;
            } else {
                buf += ch;
            }
        }
        flush();
        return nodes;
    }

    function convertChildren(parent) {
        const out = [];
        if (!parent || !parent.childNodes) return out;
        for (let i = 0; i < parent.childNodes.length; i++) {
            const ch = parent.childNodes[i];
            if (ch.nodeType === 1) {
                const converted = convertNode(ch);
                if (Array.isArray(converted)) {
                    for (const x of converted) if (x) out.push(x);
                } else if (converted) {
                    out.push(converted);
                }
            }
        }
        return out;
    }

    function convertNode(node) {
        const name = localName(node);
        switch (name) {
            case 'oMathPara': {
                const inner = childrenByName(node, 'oMath');
                const math = mk('math');
                math.setAttribute('display', 'block');
                for (const m of inner) {
                    const kids = convertChildren(m);
                    math.appendChild(wrapRow(kids));
                }
                return math;
            }
            case 'oMath': {
                const math = mk('math');
                math.setAttribute('display', 'inline');
                const kids = convertChildren(node);
                math.appendChild(wrapRow(kids));
                return math;
            }
            case 'r': {
                const rPr = childByName(node, 'rPr');
                const isNor = rPr && childByName(rPr, 'nor') !== null;
                const tNodes = childrenByName(node, 't');
                let text = '';
                for (const t of tNodes) text += t.textContent || '';
                if (!text) return null;
                const tokens = tokenizeRunText(text, isNor);
                const scr = rPr ? getAttrVal(childByName(rPr, 'scr'), 'val') : null;
                const sty = rPr ? getAttrVal(childByName(rPr, 'sty'), 'val') : null;
                if (scr || sty) {
                    for (const tok of tokens) {
                        if (sty === 'b') tok.setAttribute('mathvariant', 'bold');
                        else if (sty === 'bi') tok.setAttribute('mathvariant', 'bold-italic');
                        else if (sty === 'p') tok.setAttribute('mathvariant', 'normal');
                        else if (scr === 'double-struck') tok.setAttribute('mathvariant', 'double-struck');
                        else if (scr === 'script') tok.setAttribute('mathvariant', 'script');
                        else if (scr === 'fraktur') tok.setAttribute('mathvariant', 'fraktur');
                    }
                }
                return tokens;
            }
            case 'f': {
                const num = wrapRow(convertChildren(childByName(node, 'num')));
                const den = wrapRow(convertChildren(childByName(node, 'den')));
                const fPr = childByName(node, 'fPr');
                const fType = fPr ? getAttrVal(childByName(fPr, 'type'), 'val') : 'bar';
                const frac = mk('mfrac');
                if (fType === 'noBar') frac.setAttribute('linethickness', '0');
                frac.appendChild(num);
                frac.appendChild(den);
                return frac;
            }
            case 'rad': {
                const degEl = childByName(node, 'deg');
                const radPr = childByName(node, 'radPr');
                const degHide = radPr ? getAttrVal(childByName(radPr, 'degHide'), 'val') : null;
                const base = wrapRow(convertChildren(childByName(node, 'e')));
                const degKids = degEl ? convertChildren(degEl) : [];
                if (degHide === '1' || degKids.length === 0) {
                    const sqrt = mk('msqrt');
                    sqrt.appendChild(base);
                    return sqrt;
                }
                const root = mk('mroot');
                root.appendChild(base);
                root.appendChild(wrapRow(degKids));
                return root;
            }
            case 'sSup': {
                const sup = mk('msup');
                sup.appendChild(wrapRow(convertChildren(childByName(node, 'e'))));
                sup.appendChild(wrapRow(convertChildren(childByName(node, 'sup'))));
                return sup;
            }
            case 'sSub': {
                const sub = mk('msub');
                sub.appendChild(wrapRow(convertChildren(childByName(node, 'e'))));
                sub.appendChild(wrapRow(convertChildren(childByName(node, 'sub'))));
                return sub;
            }
            case 'sSubSup': {
                const ss = mk('msubsup');
                ss.appendChild(wrapRow(convertChildren(childByName(node, 'e'))));
                ss.appendChild(wrapRow(convertChildren(childByName(node, 'sub'))));
                ss.appendChild(wrapRow(convertChildren(childByName(node, 'sup'))));
                return ss;
            }
            case 'sPre': {
                const mm = mk('mmultiscripts');
                mm.appendChild(wrapRow(convertChildren(childByName(node, 'e'))));
                mm.appendChild(mk('mprescripts'));
                mm.appendChild(wrapRow(convertChildren(childByName(node, 'sub'))));
                mm.appendChild(wrapRow(convertChildren(childByName(node, 'sup'))));
                return mm;
            }
            case 'nary': {
                const nPr = childByName(node, 'naryPr');
                const chr = (nPr && getAttrVal(childByName(nPr, 'chr'), 'val')) || '∫';
                const subHide = nPr && getAttrVal(childByName(nPr, 'subHide'), 'val') === '1';
                const supHide = nPr && getAttrVal(childByName(nPr, 'supHide'), 'val') === '1';
                const subKids = !subHide ? convertChildren(childByName(node, 'sub')) : [];
                const supKids = !supHide ? convertChildren(childByName(node, 'sup')) : [];
                const opEl = mk('mo', chr);
                opEl.setAttribute('largeop', 'true');
                let opNode = opEl;
                const isUnderOver = chr === '∑' || chr === '∏' || chr === '⋃' || chr === '⋂' || chr === 'lim';
                if (subKids.length > 0 && supKids.length > 0) {
                    const wrap = mk(isUnderOver ? 'munderover' : 'msubsup');
                    wrap.appendChild(opEl);
                    wrap.appendChild(wrapRow(subKids));
                    wrap.appendChild(wrapRow(supKids));
                    opNode = wrap;
                } else if (subKids.length > 0) {
                    const wrap = mk(isUnderOver ? 'munder' : 'msub');
                    wrap.appendChild(opEl);
                    wrap.appendChild(wrapRow(subKids));
                    opNode = wrap;
                } else if (supKids.length > 0) {
                    const wrap = mk(isUnderOver ? 'mover' : 'msup');
                    wrap.appendChild(opEl);
                    wrap.appendChild(wrapRow(supKids));
                    opNode = wrap;
                }
                const row = mk('mrow');
                row.appendChild(opNode);
                const eKids = convertChildren(childByName(node, 'e'));
                if (eKids.length > 0) row.appendChild(wrapRow(eKids));
                return row;
            }
            case 'd': {
                const dPr = childByName(node, 'dPr');
                const orDefault = function(v, fb) { return (v === null || v === undefined) ? fb : v; };
                const begChr = orDefault(dPr && getAttrVal(childByName(dPr, 'begChr'), 'val'), '(');
                const endChr = orDefault(dPr && getAttrVal(childByName(dPr, 'endChr'), 'val'), ')');
                const sepChr = orDefault(dPr && getAttrVal(childByName(dPr, 'sepChr'), 'val'), '|');
                const row = mk('mrow');
                if (begChr) {
                    const open = mk('mo', begChr);
                    open.setAttribute('stretchy', 'true');
                    row.appendChild(open);
                }
                const parts = childrenByName(node, 'e');
                for (let i = 0; i < parts.length; i++) {
                    if (i > 0 && sepChr) {
                        const sep = mk('mo', sepChr);
                        sep.setAttribute('stretchy', 'true');
                        row.appendChild(sep);
                    }
                    row.appendChild(wrapRow(convertChildren(parts[i])));
                }
                if (endChr) {
                    const close = mk('mo', endChr);
                    close.setAttribute('stretchy', 'true');
                    row.appendChild(close);
                }
                return row;
            }
            case 'm': {
                const table = mk('mtable');
                const rows = childrenByName(node, 'mr');
                for (const mr of rows) {
                    const mtr = mk('mtr');
                    const cells = childrenByName(mr, 'e');
                    for (const c of cells) {
                        const mtd = mk('mtd');
                        mtd.appendChild(wrapRow(convertChildren(c)));
                        mtr.appendChild(mtd);
                    }
                    table.appendChild(mtr);
                }
                return table;
            }
            case 'eqArr': {
                const table = mk('mtable');
                table.setAttribute('columnalign', 'left');
                const lines = childrenByName(node, 'e');
                for (const ln of lines) {
                    const mtr = mk('mtr');
                    const mtd = mk('mtd');
                    mtd.appendChild(wrapRow(convertChildren(ln)));
                    mtr.appendChild(mtd);
                    table.appendChild(mtr);
                }
                return table;
            }
            case 'acc': {
                const accPr = childByName(node, 'accPr');
                const chr = (accPr && getAttrVal(childByName(accPr, 'chr'), 'val')) || '\u0302';
                const over = mk('mover');
                over.setAttribute('accent', 'true');
                over.appendChild(wrapRow(convertChildren(childByName(node, 'e'))));
                over.appendChild(mk('mo', chr));
                return over;
            }
            case 'bar': {
                const barPr = childByName(node, 'barPr');
                const pos = barPr ? getAttrVal(childByName(barPr, 'pos'), 'val') : 'top';
                const el = mk(pos === 'bot' ? 'munder' : 'mover');
                el.setAttribute(pos === 'bot' ? 'accentunder' : 'accent', 'true');
                el.appendChild(wrapRow(convertChildren(childByName(node, 'e'))));
                el.appendChild(mk('mo', pos === 'bot' ? '_' : '‾'));
                return el;
            }
            case 'limLow': {
                const el = mk('munder');
                el.appendChild(wrapRow(convertChildren(childByName(node, 'e'))));
                el.appendChild(wrapRow(convertChildren(childByName(node, 'lim'))));
                return el;
            }
            case 'limUpp': {
                const el = mk('mover');
                el.appendChild(wrapRow(convertChildren(childByName(node, 'e'))));
                el.appendChild(wrapRow(convertChildren(childByName(node, 'lim'))));
                return el;
            }
            case 'func': {
                const row = mk('mrow');
                const fn = convertChildren(childByName(node, 'fName'));
                for (const x of fn) row.appendChild(x);
                const arg = convertChildren(childByName(node, 'e'));
                if (arg.length > 0) row.appendChild(wrapRow(arg));
                return row;
            }
            case 'box':
            case 'borderBox':
            case 'groupChr':
            case 'e':
            case 'fName':
                return wrapRow(convertChildren(node));
            case 'fPr':
            case 'rPr':
            case 'dPr':
            case 'radPr':
            case 'naryPr':
            case 'accPr':
            case 'barPr':
            case 'mPr':
            case 'ctrlPr':
                return null;
            default: {
                const kids = convertChildren(node);
                return kids.length > 0 ? wrapRow(kids) : null;
            }
        }
    }

    function convertOmmlNodeToMathMl(ommlNode) {
        try {
            const res = convertNode(ommlNode);
            if (!res) return null;
            if (localName(res) === 'math') return res;
            const math = mk('math');
            math.setAttribute('display', 'inline');
            math.appendChild(res);
            return math;
        } catch (_err) {
            return null;
        }
    }

    /**
     * Scans a DOCX ArrayBuffer via JSZip, extracts every <m:oMathPara>/<m:oMath>
     * equation in document order, and returns a map of { placeholderToken -> MathML HTML string }
     * along with a patched DOCX ArrayBuffer where placeholders survive docx-preview rendering!
     */
    async function extractAndInjectOmmlPlaceholders(arrayBuffer) {
        if (typeof JSZip === 'undefined') return { buffer: arrayBuffer, mathMap: {} };
        const zip = await JSZip.loadAsync(arrayBuffer);
        const partRx = /^word\/(document|header\d*|footer\d*|footnotes|endnotes)\.xml$/i;
        const partNames = Object.keys(zip.files).filter(name => partRx.test(name));
        if (partNames.length === 0) return { buffer: arrayBuffer, mathMap: {} };

        const parser = new DOMParser();
        const serializer = new XMLSerializer();
        const mathMap = {};
        let counter = 0;
        let modifiedAny = false;
        const W_NS = 'http://schemas.openxmlformats.org/wordprocessingml/2006/main';

        for (const partName of partNames) {
            const partEntry = zip.file(partName);
            if (!partEntry) continue;
            const xmlText = await partEntry.async('string');
            if (xmlText.indexOf('oMath') < 0) continue;

            const xmlDoc = parser.parseFromString(xmlText, 'application/xml');
            if (xmlDoc.getElementsByTagName('parsererror').length > 0) continue;

            const allNodes = [];
            (function walk(el) {
                if (!el || el.nodeType !== 1) return;
                const ln = localName(el);
                if (ln === 'oMathPara' || ln === 'oMath') {
                    allNodes.push(el);
                    return;
                }
                for (let i = 0; i < el.childNodes.length; i++) walk(el.childNodes[i]);
            })(xmlDoc.documentElement);

            if (allNodes.length === 0) continue;

            let partModified = false;
            for (const node of allNodes) {
                const mathMl = convertOmmlNodeToMathMl(node);
                if (!mathMl || !node.parentNode) continue;
                const isBlock = localName(node) === 'oMathPara';
                const token = '[[OFFISH_MATH_' + (++counter) + ']]';
                mathMap[token] = { html: mathMl.outerHTML, isBlock: isBlock };
                const r = xmlDoc.createElementNS(W_NS, 'w:r');
                const t = xmlDoc.createElementNS(W_NS, 'w:t');
                t.textContent = token;
                r.appendChild(t);
                node.parentNode.replaceChild(r, node);
                partModified = true;
            }
            if (partModified) {
                zip.file(partName, serializer.serializeToString(xmlDoc));
                modifiedAny = true;
            }
        }

        if (!modifiedAny) return { buffer: arrayBuffer, mathMap: {} };
        const patchedBuffer = await zip.generateAsync({ type: 'arraybuffer' });
        return { buffer: patchedBuffer, mathMap: mathMap };
    }

    function hydrateMathPlaceholders(container, mathMap) {
        if (!mathMap) return;
        const keys = Object.keys(mathMap);
        if (keys.length === 0) return;

        const walker = document.createTreeWalker(container, NodeFilter.SHOW_TEXT, null);
        const textNodes = [];
        let n;
        while ((n = walker.nextNode())) {
            if (n.nodeValue && n.nodeValue.indexOf('[[OFFISH_MATH_') >= 0) {
                textNodes.push(n);
            }
        }

        const regex = /\[\[OFFISH_MATH_\d+\]\]/g;
        for (const textNode of textNodes) {
            const val = textNode.nodeValue;
            const frag = document.createDocumentFragment();
            let lastIdx = 0;
            let match;
            regex.lastIndex = 0;
            while ((match = regex.exec(val)) !== null) {
                if (match.index > lastIdx) {
                    frag.appendChild(document.createTextNode(val.slice(lastIdx, match.index)));
                }
                const entry = mathMap[match[0]];
                if (entry) {
                    const wrap = document.createElement(entry.isBlock ? 'div' : 'span');
                    wrap.className = entry.isBlock ? 'offish-math-block' : 'offish-math-inline';
                    if (entry.isBlock) {
                        wrap.style.cssText = 'display:block;text-align:center;margin:8pt 0;font-size:1.08em;';
                    } else {
                        wrap.style.cssText = 'display:inline-block;vertical-align:middle;margin:0 1pt;';
                    }
                    wrap.innerHTML = entry.html;
                    frag.appendChild(wrap);
                } else {
                    frag.appendChild(document.createTextNode(match[0]));
                }
                lastIdx = regex.lastIndex;
            }
            if (lastIdx < val.length) {
                frag.appendChild(document.createTextNode(val.slice(lastIdx)));
            }
            textNode.parentNode.replaceChild(frag, textNode);
        }
    }

    global.OffishOmml = {
        convertOmmlNodeToMathMl: convertOmmlNodeToMathMl,
        extractAndInjectOmmlPlaceholders: extractAndInjectOmmlPlaceholders,
        hydrateMathPlaceholders: hydrateMathPlaceholders
    };
})(window);

