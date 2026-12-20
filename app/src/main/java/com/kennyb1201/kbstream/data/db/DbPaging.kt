package com.kennyb1201.kbstream.data.db

/**
 * Fixed chunk size for the bounded keyset/offset reads introduced by Batch G
 * (fifth sweep remainders). No caller may grow a whole table into one list in a
 * single query; every whole-table consumer pages with this size.
 */
internal const val DB_PAGE_SIZE = 200
