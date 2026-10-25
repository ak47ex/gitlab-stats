package com.suenara.gitlabstats.usecase.html

/**
 * Shared inline `<script>` fragments for report generators.
 *
 * No external JS is allowed (no CDN access, see CLAUDE.md) - every report inlines its own
 * script. The snippets below are wiring that repeats byte-for-byte across generators today
 * (verified before extraction, plan warm-yawning-kazoo.md priority 2.1) and are meant to be
 * concatenated into a generator's own `<script>` block, not to replace it.
 */
object ReportScripts {

    /**
     * Client-side HTML escaping, mirroring [HtmlEscaping.escapeHtml].
     *
     * Pages that build markup in the browser (the comparison panel, for instance) put
     * GitLab-controlled names into `innerHTML`, where server-side escaping no longer
     * applies. Declared at script scope on purpose: a helper defined inside one function
     * is invisible to the next one, which is exactly how the comparison panel once broke
     * with a ReferenceError - Kotlin cannot catch that, since this is a string template.
     */
    const val ESCAPE_HTML_JS = """
        const escapeHtmlJs = s => String(s)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
    """

    /**
     * Global `[data-tooltip]` hover handler: shows a floating `.tooltip` div near the
     * hovered element and removes it on mouse leave. Identical in every generator that
     * renders tooltips.
     */
    const val TOOLTIP_HANDLER_JS = """
        // Tooltip handling
        document.addEventListener('mouseenter', e => {
            const target = e.target.closest('[data-tooltip]');
            if (!target) return;

            document.querySelectorAll('.tooltip').forEach(t => t.remove());
            const tooltip = document.createElement('div');
            tooltip.className = 'tooltip';
            tooltip.innerHTML = target.dataset.tooltip.replace(/\\n/g, '<br>');
            document.body.appendChild(tooltip);

            const rect = target.getBoundingClientRect();
            let left = rect.left;
            let top = rect.top - tooltip.offsetHeight - 8;

            if (left + tooltip.offsetWidth > window.innerWidth) {
                left = window.innerWidth - tooltip.offsetWidth - 10;
            }
            if (top < 10) {
                top = rect.bottom + 8;
            }

            tooltip.style.left = left + 'px';
            tooltip.style.top = top + 'px';
        }, true);

        document.addEventListener('mouseleave', e => {
            if (e.target.closest('[data-tooltip]')) {
                document.querySelectorAll('.tooltip').forEach(t => t.remove());
            }
        }, true);
    """

    /**
     * Generic client-side table sorting, attached via `data-sortable="true"` on a
     * `<table>` and `data-sort-key="<key>"` on its sortable `<th>` elements.
     *
     * Each `<td>` that participates in sorting for a given column carries a matching
     * `data-sort-value` attribute holding the value to compare (a plain number for
     * numeric columns, epoch millis for durations formatted as "2ч 30м"). Cells without
     * `data-sort-value` fall back to their trimmed `textContent`, compared as numbers
     * when possible and as strings otherwise - so a table can mix a couple of
     * `data-sort-value` columns with plain-text ones without extra wiring.
     *
     * Call `initSortableTables()` once per page (after the tables are rendered); it
     * re-scans the DOM for `[data-sortable="true"]` tables and wires up every one
     * it finds, which also makes it safe to call again after replacing table content
     * (e.g. an interval tab switch that swaps `<tbody>` markup).
     */
    const val SORTABLE_TABLE_JS = """
        // Generic table sorting
        function initSortableTables() {
            document.querySelectorAll('table[data-sortable="true"]').forEach(table => {
                table.querySelectorAll('th.sortable').forEach(th => {
                    if (th.dataset.sortWired === 'true') return;
                    th.dataset.sortWired = 'true';
                    if (!th.querySelector('.sort-arrow')) {
                        th.appendChild(document.createElement('span')).className = 'sort-arrow';
                    }
                    th.addEventListener('click', () => sortTableByColumn(table, th));
                });
            });
        }

        function sortCellValue(cell) {
            if (!cell) return '';
            if (cell.dataset.sortValue !== undefined) return cell.dataset.sortValue;
            return cell.textContent.trim();
        }

        function sortTableByColumn(table, th) {
            const headerRow = th.parentElement;
            const columnIndex = Array.prototype.indexOf.call(headerRow.children, th);
            const tbody = table.tBodies[0];
            if (!tbody) return;

            const currentDirection = th.classList.contains('sort-asc') ? 'asc'
                : th.classList.contains('sort-desc') ? 'desc' : null;
            const nextDirection = currentDirection === 'asc' ? 'desc' : 'asc';

            headerRow.querySelectorAll('th.sortable').forEach(other => {
                other.classList.remove('sort-asc', 'sort-desc');
            });
            th.classList.add(nextDirection === 'asc' ? 'sort-asc' : 'sort-desc');

            const rows = Array.prototype.slice.call(tbody.rows);
            rows.sort((rowA, rowB) => {
                const rawA = sortCellValue(rowA.children[columnIndex]);
                const rawB = sortCellValue(rowB.children[columnIndex]);
                const numA = parseFloat(rawA);
                const numB = parseFloat(rawB);
                const bothNumeric = !isNaN(numA) && !isNaN(numB) && rawA !== '' && rawB !== '';
                let result;
                if (bothNumeric) {
                    result = numA - numB;
                } else {
                    result = String(rawA).localeCompare(String(rawB), 'ru');
                }
                return nextDirection === 'asc' ? result : -result;
            });

            rows.forEach(row => tbody.appendChild(row));
        }
    """

    /**
     * Generic client-side search/filter, attached via `data-search-target="<selector>"`
     * on a search `<input>`. `<selector>` picks the filterable items (e.g. table rows or
     * cards); each item is matched against the input value using its `data-search-text`
     * attribute (already lower-cased at generation time) or, if absent, its own
     * lower-cased `textContent`. Matching items keep their original `display` value
     * (read once and cached), non-matching ones are hidden.
     *
     * Optional `data-search-groups="<selector>"` on the same `<input>` names container
     * elements (e.g. a project section wrapping several report rows) that should hide
     * themselves once none of their filterable items remain visible - so a search that
     * empties a whole group doesn't leave a dangling header behind.
     */
    const val SEARCH_FILTER_JS = """
        // Generic search/filter
        function initSearchFilters() {
            document.querySelectorAll('input[data-search-target]').forEach(input => {
                if (input.dataset.searchWired === 'true') return;
                input.dataset.searchWired = 'true';
                input.addEventListener('input', () => applySearchFilter(input));
            });
        }

        function applySearchFilter(input) {
            const query = input.value.trim().toLowerCase();
            const items = document.querySelectorAll(input.dataset.searchTarget);
            items.forEach(item => {
                if (!item.dataset.searchDisplay) {
                    const computedDisplay = window.getComputedStyle(item).display;
                    item.dataset.searchDisplay = computedDisplay === 'none' ? 'block' : computedDisplay;
                }
                const haystack = (item.dataset.searchText || item.textContent || '').toLowerCase();
                item.style.display = haystack.includes(query) ? item.dataset.searchDisplay : 'none';
            });

            if (input.dataset.searchGroups) {
                document.querySelectorAll(input.dataset.searchGroups).forEach(group => {
                    if (!group.dataset.searchDisplay) {
                        const computedDisplay = window.getComputedStyle(group).display;
                        group.dataset.searchDisplay = computedDisplay === 'none' ? 'block' : computedDisplay;
                    }
                    const hasVisibleItem = Array.prototype.some.call(
                        group.querySelectorAll(input.dataset.searchTarget),
                        item => item.style.display !== 'none'
                    );
                    group.style.display = hasVisibleItem ? group.dataset.searchDisplay : 'none';
                });
            }
        }
    """

    /**
     * Interval tab switching for reports with in-page interval slices.
     *
     * Contract:
     * - each tab element carries `data-interval-tab="<id>"` and calls `showInterval('<id>')`
     *   on click; the clicked id gets `.active`;
     * - each slice container carries `data-interval="<id>"`; only the active one is shown;
     * - a page-level `intervalData` object maps id -> `{ text: {...}, html: {...} }`;
     *   every element with `data-interval-text="<key>"` gets `textContent` from
     *   `text[key]`, every element with `data-interval-html="<key>"` gets `innerHTML`
     *   from `html[key]` (page-generated markup, same trust level as the static HTML).
     *
     * The `intervalData` object and the marked-up elements are per-generator; this
     * snippet is inlined into each generator's own `<script>` block.
     */
    const val INTERVAL_TABS_JS = """
        // Interval tab switching
        function showInterval(id) {
            document.querySelectorAll('[data-interval-tab]').forEach(t => {
                t.classList.toggle('active', t.dataset.intervalTab === id);
            });
            document.querySelectorAll('[data-interval]').forEach(c => {
                c.style.display = (c.dataset.interval === id) ? '' : 'none';
            });
            const data = (typeof intervalData !== 'undefined') ? intervalData[id] : null;
            if (!data) return;
            Object.entries(data.text || {}).forEach(([key, value]) => {
                document.querySelectorAll('[data-interval-text="' + key + '"]').forEach(el => {
                    el.textContent = value;
                });
            });
            Object.entries(data.html || {}).forEach(([key, value]) => {
                document.querySelectorAll('[data-interval-html="' + key + '"]').forEach(el => {
                    el.innerHTML = value;
                });
            });
        }
    """

    /**
     * Avatar fallback for images produced by
     * [com.suenara.gitlabstats.usecase.html.AvatarHtml]: when an inlined base64 avatar
     * fails to render, replaces it with the initials kept in `data-fallback`. The value
     * is assigned via textContent, so it is never parsed as markup or JS - the initials
     * come from a GitLab display name and must stay inert. Uses the capture phase
     * because `error` events do not bubble.
     */
    const val AVATAR_FALLBACK_JS = """
        // Avatar fallback
        document.addEventListener('error', e => {
            const img = e.target;
            if (img instanceof HTMLImageElement && img.dataset.fallback !== undefined) {
                const parent = img.parentElement;
                if (parent) parent.textContent = img.dataset.fallback;
            }
        }, true);
    """

    /**
     * Toggle wiring for the cross-report navigation dropdown injected by
     * [com.suenara.gitlabstats.usecase.InjectReportNavigation] (`.report-nav`, see
     * [ReportStyles.REPORT_NAV_CSS]). Opens/closes on click, closes on outside click and
     * on Escape - mirrors how the comparison panel already reacts to Escape, so the two
     * dropdowns behave consistently.
     */
    const val REPORT_NAV_TOGGLE_JS = """
        // Report navigation dropdown
        document.querySelectorAll('.report-nav-toggle').forEach(toggle => {
            toggle.addEventListener('click', e => {
                e.stopPropagation();
                const nav = toggle.closest('.report-nav');
                const wasOpen = nav.classList.contains('open');
                document.querySelectorAll('.report-nav.open').forEach(n => n.classList.remove('open'));
                if (!wasOpen) nav.classList.add('open');
            });
        });
        document.addEventListener('click', () => {
            document.querySelectorAll('.report-nav.open').forEach(n => n.classList.remove('open'));
        });
        document.addEventListener('keydown', e => {
            if (e.key === 'Escape') {
                document.querySelectorAll('.report-nav.open').forEach(n => n.classList.remove('open'));
            }
        });
    """
}
