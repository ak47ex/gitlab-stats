package com.suenara.gitlabstats.network

val PER_PAGE_LIMIT = 100

object PaginationHeader {
    //The index of the next page.
    const val NEXT_PAGE = "x-next-page"

    //The index of the current page (starting at 1).
    const val PAGE = "x-page"

    //The number of items per page.
    const val PER_PAGE = "x-per-page"

    //The index of the previous page.
    const val PREV_PAGE = "x-prev-page"

    //The total number of items.
    const val TOTAL = "x-total"

    //The total number of pages.
    const val TOTAL_PAGES = "x-total-pages"
}