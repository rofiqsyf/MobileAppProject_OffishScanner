/**
 * Offish Offline DrawingML Chart -> Crisp Vector SVG Renderer
 * Parses native Microsoft Word charts (word/charts/chart*.xml) inside .docx ZIP archives
 * and renders crisp inline vector SVG charts (Column, Bar, Line, Area, Pie, Doughnut)
 * directly inside the WebView print canvas — 100% offline, zero external dependencies.
 */
(function(global) {
    'use strict';

    const DEFAULT_SERIES_COLORS = [
        '#2F4156', '#4A6E7E', '#3B82F6', '#10B981',
        '#F59E0B', '#EF4444', '#8B5CF6', '#EC4899'
    ];

    function localName(node) {
        if (!node) return '';
        return node.localName || (node.nodeName ? node.nodeName.split(':').pop() : '');
    }

    function findFirst(parent, name) {
        if (!parent || !parent.childNodes) return null;
        for (let i = 0; i < parent.childNodes.length; i++) {
            const c = parent.childNodes[i];
            if (c.nodeType !== 1) continue;
            if (localName(c) === name) return c;
            const nested = findFirst(c, name);
            if (nested) return nested;
        }
        return null;
    }

    function directChild(parent, name) {
        if (!parent || !parent.childNodes) return null;
        for (let i = 0; i < parent.childNodes.length; i++) {
            const c = parent.childNodes[i];
            if (c.nodeType === 1 && localName(c) === name) return c;
        }
        return null;
    }

    function directChildren(parent, name) {
        const out = [];
        if (!parent || !parent.childNodes) return out;
        for (let i = 0; i < parent.childNodes.length; i++) {
            const c = parent.childNodes[i];
            if (c.nodeType === 1 && localName(c) === name) out.push(c);
        }
        return out;
    }

    function attrVal(el, name) {
        if (!el || !el.attributes) return null;
        for (let i = 0; i < el.attributes.length; i++) {
            const a = el.attributes[i];
            const ln = a.localName || a.name.split(':').pop();
            if (ln === name) return a.value;
        }
        return null;
    }

    function escXml(s) {
        return String(s || '')
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;');
    }

    function extractTitle(chartEl) {
        const titleEl = directChild(chartEl, 'title');
        if (!titleEl) return '';
        const texts = [];
        (function walk(node) {
            if (!node) return;
            if (node.nodeType === 1 && localName(node) === 't') {
                texts.push(node.textContent || '');
                return;
            }
            if (node.childNodes) {
                for (let i = 0; i < node.childNodes.length; i++) walk(node.childNodes[i]);
            }
        })(titleEl);
        return texts.join('').trim();
    }

    function normalizeZipTarget(baseDir, rawTarget) {
        if (!rawTarget) return '';
        let t = String(rawTarget).replace(/\\/g, '/').trim();
        if (!t) return '';
        const parts = t.startsWith('/') ? [] : (baseDir ? baseDir.split('/').filter(Boolean) : []);
        const rawParts = t.replace(/^\/+/, '').split('/');
        for (const seg of rawParts) {
            if (!seg || seg === '.') continue;
            if (seg === '..') {
                if (parts.length > 0) parts.pop();
            } else {
                parts.push(seg);
            }
        }
        return parts.join('/');
    }

    function extractStringCache(container) {
        const pts = [];
        if (!container) return pts;
        const ptList = [];
        (function walk(el) {
            if (!el || el.nodeType !== 1) return;
            if (localName(el) === 'pt') {
                const idx = parseInt(attrVal(el, 'idx') || '0', 10);
                if (isFinite(idx) && idx >= 0 && idx < 10000) {
                    const v = directChild(el, 'v');
                    ptList.push({ idx: idx, val: v ? (v.textContent || '').trim() : '' });
                }
                return;
            }
            for (let i = 0; i < el.childNodes.length; i++) walk(el.childNodes[i]);
        })(container);
        ptList.sort((a, b) => a.idx - b.idx);
        for (const p of ptList) pts[p.idx] = p.val;
        return pts;
    }

    function extractNumCache(container) {
        const pts = [];
        if (!container) return pts;
        const ptList = [];
        (function walk(el) {
            if (!el || el.nodeType !== 1) return;
            if (localName(el) === 'pt') {
                const idx = parseInt(attrVal(el, 'idx') || '0', 10);
                if (isFinite(idx) && idx >= 0 && idx < 10000) {
                    const v = directChild(el, 'v');
                    const num = v ? parseFloat(v.textContent || '0') : 0;
                    ptList.push({ idx: idx, val: isFinite(num) ? num : 0 });
                }
                return;
            }
            for (let i = 0; i < el.childNodes.length; i++) walk(el.childNodes[i]);
        })(container);
        ptList.sort((a, b) => a.idx - b.idx);
        for (const p of ptList) pts[p.idx] = p.val;
        return pts;
    }

    function extractSeriesColor(serEl, fallbackIdx) {
        const spPr = directChild(serEl, 'spPr');
        if (spPr) {
            const srgb = findFirst(spPr, 'srgbClr');
            const hex = srgb ? attrVal(srgb, 'val') : null;
            if (hex && /^[0-9A-Fa-f]{6}$/.test(hex)) return '#' + hex;
        }
        return DEFAULT_SERIES_COLORS[fallbackIdx % DEFAULT_SERIES_COLORS.length];
    }

    function parseChartXml(xmlText) {
        const doc = new DOMParser().parseFromString(xmlText, 'application/xml');
        if (doc.getElementsByTagName('parsererror').length > 0) return null;

        const chartEl = findFirst(doc.documentElement, 'chart');
        if (!chartEl) return null;
        const plotArea = directChild(chartEl, 'plotArea');
        if (!plotArea) return null;

        const chartTypes = ['barChart', 'bar3DChart', 'lineChart', 'line3DChart', 'areaChart', 'pieChart', 'pie3DChart', 'doughnutChart'];
        let chartNode = null;
        let detectedType = '';
        for (const ct of chartTypes) {
            const found = directChild(plotArea, ct);
            if (found) {
                chartNode = found;
                detectedType = ct;
                break;
            }
        }
        if (!chartNode) return null;

        const isHorizontalBar = (detectedType === 'barChart' || detectedType === 'bar3DChart') &&
            attrVal(directChild(chartNode, 'barDir'), 'val') === 'bar';
        const groupingVal = attrVal(directChild(chartNode, 'grouping'), 'val') || '';
        const isStacked = groupingVal === 'stacked' || groupingVal === 'percentStacked';
        const isPercentStacked = groupingVal === 'percentStacked';

        const serNodes = directChildren(chartNode, 'ser');
        const series = [];
        let categories = [];

        for (let i = 0; i < serNodes.length; i++) {
            const ser = serNodes[i];
            const tx = directChild(ser, 'tx');
            let name = 'Seri ' + (i + 1);
            if (tx) {
                const txV = findFirst(tx, 'v');
                if (txV && txV.textContent) name = txV.textContent.trim();
            }
            const cat = directChild(ser, 'cat');
            if (cat && categories.length === 0) {
                categories = extractStringCache(cat);
            }
            const val = directChild(ser, 'val');
            const values = extractNumCache(val);
            series.push({
                name: name,
                values: values,
                color: extractSeriesColor(ser, i)
            });
        }

        if (series.length === 0) return null;
        const maxLen = Math.max(categories.length, ...series.map(s => s.values.length), 0);
        if (maxLen === 0) return null;
        while (categories.length < maxLen) categories.push(String(categories.length + 1));
        for (const s of series) {
            for (let i = 0; i < maxLen; i++) {
                if (s.values[i] === undefined) s.values[i] = 0;
            }
        }

        return {
            title: extractTitle(chartEl),
            type: detectedType,
            isHorizontalBar: isHorizontalBar,
            isStacked: isStacked,
            isPercentStacked: isPercentStacked,
            categories: categories,
            series: series
        };
    }

    function fmtNum(v) {
        if (!isFinite(v)) return '0';
        if (Math.abs(v) >= 1e6) return (v / 1e6).toFixed(1) + 'M';
        if (Math.abs(v) >= 1e3) return (v / 1e3).toFixed(1) + 'k';
        return Math.abs(v - Math.round(v)) < 0.01 ? String(Math.round(v)) : v.toFixed(1);
    }

    function renderLegend(series, width, y) {
        let out = '';
        const itemW = Math.min(120, Math.max(70, (width - 40) / Math.max(1, series.length)));
        const totalW = itemW * series.length;
        let x = Math.max(20, (width - totalW) / 2);
        for (const s of series) {
            out += '<rect x="' + x.toFixed(1) + '" y="' + (y - 8).toFixed(1) + '" width="9" height="9" rx="2" fill="' + escXml(s.color) + '"/>';
            const label = s.name.length > 16 ? s.name.slice(0, 15) + '…' : s.name;
            out += '<text x="' + (x + 13).toFixed(1) + '" y="' + y.toFixed(1) + '" font-size="9.5" fill="#334155">' + escXml(label) + '</text>';
            x += itemW;
        }
        return out;
    }

    function renderPieOrDoughnut(chart, width, height) {
        const isDoughnut = chart.type === 'doughnutChart';
        const vals = chart.series[0].values.map(v => (isFinite(v) && v > 0 ? v : 0));
        const total = vals.reduce((a, b) => a + b, 0);
        if (!isFinite(total) || total <= 0) {
            return '<text x="' + (width / 2).toFixed(1) + '" y="' + (height / 2).toFixed(1) + '" text-anchor="middle" font-size="11" fill="#64748B">Tidak ada data grafik positif</text>';
        }
        const cx = width * 0.36;
        const cy = height * 0.54;
        const r = Math.min(width * 0.28, height * 0.36);
        const innerR = isDoughnut ? r * 0.52 : 0;

        let angle = -Math.PI / 2;
        let svg = '';
        for (let i = 0; i < vals.length; i++) {
            const frac = vals[i] / total;
            if (frac <= 0) continue;
            const nextAngle = angle + frac * Math.PI * 2;
            const largeArc = frac > 0.5 ? 1 : 0;
            const x1 = cx + r * Math.cos(angle);
            const y1 = cy + r * Math.sin(angle);
            const x2 = cx + r * Math.cos(nextAngle);
            const y2 = cy + r * Math.sin(nextAngle);
            const color = DEFAULT_SERIES_COLORS[i % DEFAULT_SERIES_COLORS.length];
            if (frac >= 0.999) {
                svg += '<circle cx="' + cx.toFixed(1) + '" cy="' + cy.toFixed(1) + '" r="' + r.toFixed(1) + '" fill="' + color + '" stroke="#ffffff" stroke-width="1"/>';
            } else if (isDoughnut) {
                const ix1 = cx + innerR * Math.cos(nextAngle);
                const iy1 = cy + innerR * Math.sin(nextAngle);
                const ix2 = cx + innerR * Math.cos(angle);
                const iy2 = cy + innerR * Math.sin(angle);
                const d = 'M ' + x1.toFixed(1) + ' ' + y1.toFixed(1) +
                    ' A ' + r.toFixed(1) + ' ' + r.toFixed(1) + ' 0 ' + largeArc + ' 1 ' + x2.toFixed(1) + ' ' + y2.toFixed(1) +
                    ' L ' + ix1.toFixed(1) + ' ' + iy1.toFixed(1) +
                    ' A ' + innerR.toFixed(1) + ' ' + innerR.toFixed(1) + ' 0 ' + largeArc + ' 0 ' + ix2.toFixed(1) + ' ' + iy2.toFixed(1) + ' Z';
                svg += '<path d="' + d + '" fill="' + color + '" stroke="#ffffff" stroke-width="1.2"/>';
            } else {
                const d = 'M ' + cx.toFixed(1) + ' ' + cy.toFixed(1) +
                    ' L ' + x1.toFixed(1) + ' ' + y1.toFixed(1) +
                    ' A ' + r.toFixed(1) + ' ' + r.toFixed(1) + ' 0 ' + largeArc + ' 1 ' + x2.toFixed(1) + ' ' + y2.toFixed(1) + ' Z';
                svg += '<path d="' + d + '" fill="' + color + '" stroke="#ffffff" stroke-width="1.2"/>';
            }
            angle = nextAngle;
        }
        if (isDoughnut) {
            svg += '<circle cx="' + cx.toFixed(1) + '" cy="' + cy.toFixed(1) + '" r="' + (innerR - 0.5).toFixed(1) + '" fill="#ffffff"/>';
        }
        // Right-side legend with percentages
        const lx = width * 0.66;
        let ly = 56;
        for (let i = 0; i < vals.length && ly < height - 14; i++) {
            const color = DEFAULT_SERIES_COLORS[i % DEFAULT_SERIES_COLORS.length];
            const pct = ((vals[i] / total) * 100).toFixed(1);
            const label = String(chart.categories[i] || '').slice(0, 16);
            svg += '<rect x="' + lx.toFixed(1) + '" y="' + (ly - 8).toFixed(1) + '" width="9" height="9" rx="2" fill="' + color + '"/>';
            svg += '<text x="' + (lx + 13).toFixed(1) + '" y="' + ly.toFixed(1) + '" font-size="9.5" fill="#334155">' + escXml(label) + ' (' + pct + '%)</text>';
            ly += 15;
        }
        return svg;
    }

    function renderChartToSvg(chart, widthPt, heightPt) {
        const W = Math.max(260, Math.min(540, widthPt || 440));
        const H = Math.max(165, Math.min(340, heightPt || 230));

        let body = '<rect x="0.5" y="0.5" width="' + (W - 1) + '" height="' + (H - 1) + '" rx="4" fill="#FFFFFF" stroke="#E2E8F0"/>';
        if (chart.title) {
            body += '<text x="' + (W / 2).toFixed(1) + '" y="22" text-anchor="middle" font-size="12" font-weight="bold" fill="#1E293B">' + escXml(chart.title) + '</text>';
        }

        if (chart.type === 'pieChart' || chart.type === 'pie3DChart' || chart.type === 'doughnutChart') {
            body += renderPieOrDoughnut(chart, W, H);
            return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + W + ' ' + H + '" width="' + W + '" height="' + H + '" style="max-width:100%;height:auto;display:block;margin:6pt auto;">' + body + '</svg>';
        }

        const padL = chart.isHorizontalBar ? 74 : 44;
        const padR = 16;
        const padT = chart.title ? 34 : 18;
        const padB = chart.series.length > 1 ? 42 : 28;
        const plotW = W - padL - padR;
        const plotH = H - padT - padB;
        const cats = chart.categories;
        const nCats = cats.length;

        let maxVal = 0;
        let minVal = 0;
        if (chart.isPercentStacked) {
            maxVal = 100;
            minVal = 0;
        } else if (chart.isStacked) {
            for (let i = 0; i < nCats; i++) {
                let posSum = 0;
                let negSum = 0;
                for (const s of chart.series) {
                    const v = isFinite(s.values[i]) ? s.values[i] : 0;
                    if (v >= 0) posSum += v; else negSum += v;
                }
                if (posSum > maxVal) maxVal = posSum;
                if (negSum < minVal) minVal = negSum;
            }
        } else {
            for (const s of chart.series) {
                for (const rawV of s.values) {
                    const v = isFinite(rawV) ? rawV : 0;
                    if (v > maxVal) maxVal = v;
                    if (v < minVal) minVal = v;
                }
            }
        }
        if (!isFinite(maxVal) || !isFinite(minVal) || maxVal === minVal) {
            minVal = isFinite(minVal) ? minVal : 0;
            maxVal = minVal + 10;
        }
        const span = chart.isPercentStacked ? 100 : (maxVal - minVal) * 1.08;
        if (!isFinite(span) || span <= 0) {
            return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + W + ' ' + H + '" width="' + W + '" height="' + H + '">' + body + '</svg>';
        }
        if (!chart.isPercentStacked) {
            maxVal = minVal + span;
        }

        function seriesValueAt(si, i) {
            const rawV = isFinite(chart.series[si].values[i]) ? chart.series[si].values[i] : 0;
            if (!chart.isPercentStacked) return rawV;
            let catSum = 0;
            for (const s of chart.series) catSum += Math.abs(isFinite(s.values[i]) ? s.values[i] : 0);
            return catSum > 0 ? (Math.abs(rawV) / catSum) * 100 : 0;
        }

        // Horizontal gridlines & Y ticks (for vertical charts)
        if (!chart.isHorizontalBar) {
            const ticks = 4;
            for (let t = 0; t <= ticks; t++) {
                const frac = t / ticks;
                const y = padT + plotH * (1 - frac);
                const val = minVal + span * frac;
                body += '<line x1="' + padL + '" y1="' + y.toFixed(1) + '" x2="' + (padL + plotW) + '" y2="' + y.toFixed(1) + '" stroke="#E2E8F0" stroke-width="0.7"/>';
                body += '<text x="' + (padL - 5) + '" y="' + (y + 3).toFixed(1) + '" text-anchor="end" font-size="8.5" fill="#64748B">' + escXml(fmtNum(val)) + '</text>';
            }
        }
        body += '<line x1="' + padL + '" y1="' + (padT + plotH) + '" x2="' + (padL + plotW) + '" y2="' + (padT + plotH) + '" stroke="#94A3B8" stroke-width="1"/>';

        const yZero = padT + plotH * (1 - (0 - minVal) / span);

        if (chart.type === 'lineChart' || chart.type === 'line3DChart' || chart.type === 'areaChart') {
            for (let i = 0; i < nCats; i++) {
                const x = nCats === 1 ? padL + plotW / 2 : padL + (i / (nCats - 1)) * plotW;
                const lbl = String(cats[i] || '').slice(0, 10);
                body += '<text x="' + x.toFixed(1) + '" y="' + (padT + plotH + 13) + '" text-anchor="middle" font-size="8.5" fill="#475569">' + escXml(lbl) + '</text>';
            }
            const cumPos = new Array(nCats).fill(0);
            for (let si = 0; si < chart.series.length; si++) {
                const s = chart.series[si];
                const pts = [];
                const basePts = [];
                for (let i = 0; i < nCats; i++) {
                    const x = nCats === 1 ? padL + plotW / 2 : padL + (i / (nCats - 1)) * plotW;
                    const v = seriesValueAt(si, i);
                    const effVal = chart.isStacked ? cumPos[i] + Math.max(0, v) : v;
                    const y = padT + plotH * (1 - (effVal - minVal) / span);
                    const by = padT + plotH * (1 - ((chart.isStacked ? cumPos[i] : 0) - minVal) / span);
                    pts.push([x, y]);
                    basePts.push([x, by]);
                    if (chart.isStacked) cumPos[i] = effVal;
                }
                if (chart.type === 'areaChart' && pts.length > 1) {
                    const revBase = basePts.slice().reverse().map(p => 'L ' + p[0].toFixed(1) + ' ' + p[1].toFixed(1)).join(' ');
                    const d = 'M ' + pts[0][0].toFixed(1) + ' ' + pts[0][1].toFixed(1) + ' ' +
                        pts.slice(1).map(p => 'L ' + p[0].toFixed(1) + ' ' + p[1].toFixed(1)).join(' ') + ' ' + revBase + ' Z';
                    body += '<path d="' + d + '" fill="' + escXml(s.color) + '" fill-opacity="0.28"/>';
                }
                if (pts.length > 1) {
                    body += '<polyline fill="none" stroke="' + escXml(s.color) + '" stroke-width="2" points="' +
                        pts.map(p => p[0].toFixed(1) + ',' + p[1].toFixed(1)).join(' ') + '"/>';
                }
                for (const p of pts) {
                    body += '<circle cx="' + p[0].toFixed(1) + '" cy="' + p[1].toFixed(1) + '" r="2.8" fill="' + escXml(s.color) + '" stroke="#ffffff" stroke-width="0.8"/>';
                }
            }
        } else if (chart.isHorizontalBar) {
            const xZero = padL + plotW * ((0 - minVal) / span);
            body += '<line x1="' + xZero.toFixed(1) + '" y1="' + padT + '" x2="' + xZero.toFixed(1) + '" y2="' + (padT + plotH) + '" stroke="#94A3B8" stroke-width="0.9"/>';
            const groupH = plotH / Math.max(1, nCats);
            const barH = Math.max(4, (groupH * 0.72) / (chart.isStacked ? 1 : chart.series.length));
            for (let i = 0; i < nCats; i++) {
                const gy = padT + i * groupH;
                const lbl = String(cats[i] || '').slice(0, 12);
                body += '<text x="' + (padL - 5) + '" y="' + (gy + groupH * 0.55).toFixed(1) + '" text-anchor="end" font-size="8.5" fill="#475569">' + escXml(lbl) + '</text>';
                let posAcc = 0;
                let negAcc = 0;
                for (let si = 0; si < chart.series.length; si++) {
                    const v = seriesValueAt(si, i);
                    const w = (Math.abs(v) / span) * plotW;
                    const y = chart.isStacked ? gy + (groupH - barH) / 2 : gy + groupH * 0.14 + si * barH;
                    let x;
                    if (chart.isStacked) {
                        if (v >= 0) { x = xZero + posAcc; posAcc += w; }
                        else { negAcc += w; x = xZero - negAcc; }
                    } else {
                        x = v >= 0 ? xZero : xZero - w;
                    }
                    body += '<rect x="' + x.toFixed(1) + '" y="' + y.toFixed(1) + '" width="' + Math.max(0.5, w).toFixed(1) + '" height="' + Math.max(2, barH - 1).toFixed(1) + '" fill="' + escXml(chart.series[si].color) + '"/>';
                }
            }
        } else {
            const groupW = plotW / Math.max(1, nCats);
            const barW = Math.max(4, (groupW * 0.72) / (chart.isStacked ? 1 : chart.series.length));
            for (let i = 0; i < nCats; i++) {
                const gx = padL + i * groupW;
                const lbl = String(cats[i] || '').slice(0, 10);
                body += '<text x="' + (gx + groupW / 2).toFixed(1) + '" y="' + (padT + plotH + 13) + '" text-anchor="middle" font-size="8.5" fill="#475569">' + escXml(lbl) + '</text>';
                let posAcc = 0;
                let negAcc = 0;
                for (let si = 0; si < chart.series.length; si++) {
                    const v = seriesValueAt(si, i);
                    const x = chart.isStacked ? gx + (groupW - barW) / 2 : gx + groupW * 0.14 + si * barW;
                    const h = (Math.abs(v) / span) * plotH;
                    let y;
                    if (chart.isStacked) {
                        if (v >= 0) { y = yZero - posAcc - h; posAcc += h; }
                        else { y = yZero + negAcc; negAcc += h; }
                    } else {
                        y = v >= 0 ? yZero - h : yZero;
                    }
                    body += '<rect x="' + x.toFixed(1) + '" y="' + y.toFixed(1) + '" width="' + Math.max(2, barW - 1).toFixed(1) + '" height="' + Math.max(0.5, h).toFixed(1) + '" fill="' + escXml(chart.series[si].color) + '"/>';
                }
            }
        }

        if (chart.series.length > 1) {
            body += renderLegend(chart.series, W, H - 10);
        }

        return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + W + ' ' + H + '" width="' + W + '" height="' + H + '" style="max-width:100%;height:auto;display:block;margin:6pt auto;">' + body + '</svg>';
    }

    /**
     * Scans a DOCX ArrayBuffer via JSZip, locates DrawingML <c:chart r:id="..."/> references,
     * renders each referenced word/charts/chart*.xml into crisp SVG, and replaces the drawing
     * node with a survive-docx-preview placeholder token!
     */
    async function extractAndInjectChartPlaceholders(arrayBuffer) {
        if (typeof JSZip === 'undefined') return { buffer: arrayBuffer, chartMap: {} };
        const zip = await JSZip.loadAsync(arrayBuffer);
        const partRx = /^word\/(document|header\d*|footer\d*|footnotes|endnotes)\.xml$/i;
        const partNames = Object.keys(zip.files).filter(name => partRx.test(name));
        if (partNames.length === 0) return { buffer: arrayBuffer, chartMap: {} };

        const parser = new DOMParser();
        const serializer = new XMLSerializer();
        const chartMap = {};
        const W_NS = 'http://schemas.openxmlformats.org/wordprocessingml/2006/main';
        let counter = 0;
        let modifiedAny = false;

        for (const partName of partNames) {
            const partEntry = zip.file(partName);
            const fileName = partName.split('/').pop();
            const relsEntry = zip.file('word/_rels/' + fileName + '.rels');
            if (!partEntry || !relsEntry) continue;

            const docXmlText = await partEntry.async('string');
            if (docXmlText.indexOf(':chart') < 0 && docXmlText.indexOf('chart') < 0) continue;

            const relsText = await relsEntry.async('string');
            const relsDoc = parser.parseFromString(relsText, 'application/xml');
            const relMap = {};
            const relAll = relsDoc.documentElement ? relsDoc.documentElement.childNodes : [];
            for (let i = 0; i < relAll.length; i++) {
                const rn = relAll[i];
                if (!rn || rn.nodeType !== 1 || localName(rn) !== 'Relationship') continue;
                const mode = (rn.getAttribute('TargetMode') || '').toLowerCase();
                if (mode === 'external') continue;
                const typeAttr = (rn.getAttribute('Type') || '').toLowerCase();
                const id = rn.getAttribute('Id');
                const target = rn.getAttribute('Target') || '';
                const tLow = target.toLowerCase();
                const isChartRel = typeAttr ? typeAttr.endsWith('/chart') : (tLow.indexOf('charts/') >= 0 && tLow.indexOf('chartstyle') < 0 && tLow.indexOf('chartcolor') < 0);
                if (id && target && isChartRel) {
                    relMap[id] = normalizeZipTarget('word', target);
                }
            }
            if (Object.keys(relMap).length === 0) continue;

            const docXml = parser.parseFromString(docXmlText, 'application/xml');
            if (docXml.getElementsByTagName('parsererror').length > 0) continue;

            const chartRefs = [];
            (function walk(el) {
                if (!el || el.nodeType !== 1) return;
                if (localName(el) === 'chart') {
                    const rid = attrVal(el, 'id');
                    if (rid && relMap[rid]) chartRefs.push({ chartEl: el, rid: rid, path: relMap[rid] });
                    return;
                }
                for (let i = 0; i < el.childNodes.length; i++) walk(el.childNodes[i]);
            })(docXml.documentElement);

            if (chartRefs.length === 0) continue;

            let partModified = false;
            for (const ref of chartRefs) {
                const chartFile = zip.file(ref.path);
                if (!chartFile) continue;
                const cXml = await chartFile.async('string');
                const parsed = parseChartXml(cXml);
                if (!parsed) continue;

                let drawingNode = ref.chartEl;
                let widthPt = 440;
                let heightPt = 230;
                while (drawingNode && localName(drawingNode) !== 'drawing') {
                    drawingNode = drawingNode.parentNode;
                }
                if (!drawingNode || !drawingNode.parentNode) continue;
                const extent = findFirst(drawingNode, 'extent');
                if (extent) {
                    const cx = parseFloat(attrVal(extent, 'cx') || '0');
                    const cy = parseFloat(attrVal(extent, 'cy') || '0');
                    if (cx > 12700) widthPt = cx / 12700.0;
                    if (cy > 12700) heightPt = cy / 12700.0;
                }

                const svg = renderChartToSvg(parsed, widthPt, heightPt);
                const token = '[[OFFISH_CHART_' + (++counter) + ']]';
                chartMap[token] = svg;

                const tEl = docXml.createElementNS(W_NS, 'w:t');
                tEl.textContent = token;
                if (localName(drawingNode.parentNode) === 'r') {
                    drawingNode.parentNode.replaceChild(tEl, drawingNode);
                } else {
                    const rEl = docXml.createElementNS(W_NS, 'w:r');
                    rEl.appendChild(tEl);
                    drawingNode.parentNode.replaceChild(rEl, drawingNode);
                }
                partModified = true;
            }

            if (partModified) {
                zip.file(partName, serializer.serializeToString(docXml));
                modifiedAny = true;
            }
        }

        if (!modifiedAny) return { buffer: arrayBuffer, chartMap: {} };
        const patchedBuffer = await zip.generateAsync({ type: 'arraybuffer' });
        return { buffer: patchedBuffer, chartMap: chartMap };
    }

    function hydrateChartPlaceholders(container, chartMap) {
        if (!chartMap) return;
        const keys = Object.keys(chartMap);
        if (keys.length === 0) return;

        const walker = document.createTreeWalker(container, NodeFilter.SHOW_TEXT, null);
        const textNodes = [];
        let n;
        while ((n = walker.nextNode())) {
            if (n.nodeValue && n.nodeValue.indexOf('[[OFFISH_CHART_') >= 0) {
                textNodes.push(n);
            }
        }

        const regex = /\[\[OFFISH_CHART_\d+\]\]/g;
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
                const svg = chartMap[match[0]];
                if (svg) {
                    const wrap = document.createElement('div');
                    wrap.className = 'offish-chart-svg';
                    wrap.style.cssText = 'display:block;margin:6pt auto;text-align:center;';
                    wrap.innerHTML = svg;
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

    global.OffishCharts = {
        extractAndInjectChartPlaceholders: extractAndInjectChartPlaceholders,
        hydrateChartPlaceholders: hydrateChartPlaceholders,
        parseChartXml: parseChartXml,
        renderChartToSvg: renderChartToSvg
    };
})(window);

