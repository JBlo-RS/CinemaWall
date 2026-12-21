package com.cinemawall.launcher.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import android.util.LruCache
import org.json.JSONArray

/** What the screens need to know about the library without reading it. */
data class LibraryInfo(
    /** Changes whenever the library is rebuilt, so screens know to read it again. */
    val version: Int = 0,
    val movies: Int = 0,
    val series: Int = 0,
    val movieGroups: List<String> = emptyList(),
    val seriesGroups: List<String> = emptyList(),
)

/**
 * A long list read from the database a page at a time, for the film and
 * series grids. Only the pages near what is on screen are kept.
 */
class Paged<T>(val size: Int, private val load: (offset: Int, limit: Int) -> List<T>) {
    private val pages = object : LruCache<Int, List<T>>(6) {}

    operator fun get(i: Int): T? {
        if (i < 0 || i >= size) return null
        val p = i / PAGE
        val page = pages.get(p) ?: load(p * PAGE, PAGE).also { pages.put(p, it) }
        return page.getOrNull(i - p * PAGE)
    }

    fun isEmpty() = size == 0

    companion object {
        const val PAGE = 64
        fun <T> empty() = Paged<T>(0) { _, _ -> emptyList() }
    }
}

/**
 * Films, series and guide descriptions, kept in a database on the device
 * rather than in memory. A provider can list well over 100,000 films; held
 * as objects that is more than a Firestick gives one app (192 MB on Fire OS
 * 6, 128 MB on some models), which made Cinema Wall crash every few minutes.
 *
 * Live channels and guide titles stay in memory: there are far fewer, and
 * the screens look them up constantly.
 *
 * Write-ahead logging lets the screens keep reading the old library while a
 * new one is being written, and a rebuild that fails leaves the old one in
 * place.
 */
class Library(context: Context) {

    private val file = context.getDatabasePath("library.db")
    private val db: SQLiteDatabase = open()

    private fun open(): SQLiteDatabase {
        file.parentFile?.mkdirs()
        return try {
            create()
        } catch (_: Exception) {
            // A damaged database is only a copy of what the provider sends: start again.
            SQLiteDatabase.deleteDatabase(file)
            create()
        }
    }

    private fun create(): SQLiteDatabase {
        val d = SQLiteDatabase.openOrCreateDatabase(file, null)
        d.enableWriteAheadLogging()
        // A full rebuild writes tens of MB through the log; don't leave it that size afterwards.
        d.rawQuery("PRAGMA journal_size_limit = 4194304", null).use { it.moveToFirst() }
        if (d.version != SCHEMA) {
            d.beginTransaction()
            try {
                listOf("movies", "series", "descs", "meta").forEach { d.execSQL("DROP TABLE IF EXISTS $it") }
                d.execSQL(
                    "CREATE TABLE movies (id TEXT PRIMARY KEY, title TEXT NOT NULL, tl TEXT NOT NULL, poster TEXT, " +
                        "grp TEXT NOT NULL, stream TEXT NOT NULL, year TEXT, added INTEGER NOT NULL)"
                )
                d.execSQL("CREATE INDEX movies_added ON movies (added DESC)")
                d.execSQL("CREATE INDEX movies_grp ON movies (grp, added DESC)")
                d.execSQL(
                    "CREATE TABLE series (id TEXT PRIMARY KEY, title TEXT NOT NULL, tl TEXT NOT NULL, poster TEXT, " +
                        "grp TEXT NOT NULL, added INTEGER NOT NULL, eps INTEGER NOT NULL, episodes TEXT)"
                )
                d.execSQL("CREATE INDEX series_added ON series (added DESC)")
                d.execSQL("CREATE INDEX series_grp ON series (grp, added DESC)")
                d.execSQL("CREATE TABLE descs (ch TEXT NOT NULL, start INTEGER NOT NULL, d TEXT NOT NULL, PRIMARY KEY (ch, start)) WITHOUT ROWID")
                d.execSQL("CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT)")
                d.version = SCHEMA
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
        return d
    }

    // ---------- writing ----------

    /** Adds films and series during [rebuild]. */
    inner class Writer internal constructor() : M3uParser.Sink {
        private val movieStmt: SQLiteStatement = db.compileStatement(
            "INSERT OR IGNORE INTO movies (id, title, tl, poster, grp, stream, year, added) VALUES (?,?,?,?,?,?,?,?)"
        )
        private val seriesStmt: SQLiteStatement = db.compileStatement(
            "INSERT OR IGNORE INTO series (id, title, tl, poster, grp, added, eps, episodes) VALUES (?,?,?,?,?,?,?,?)"
        )
        var movies = 0
            private set
        var series = 0
            private set

        override fun movie(v: Vod) {
            movieStmt.clearBindings()
            movieStmt.bindString(1, v.id)
            movieStmt.bindString(2, v.title)
            movieStmt.bindString(3, v.title.lowercase())
            bindOpt(movieStmt, 4, v.poster)
            movieStmt.bindString(5, v.group)
            movieStmt.bindString(6, v.stream)
            bindOpt(movieStmt, 7, v.year)
            movieStmt.bindLong(8, v.added.toLong())
            if (movieStmt.executeInsert() != -1L) movies++
        }

        override fun series(s: Series) {
            seriesStmt.clearBindings()
            seriesStmt.bindString(1, s.id)
            seriesStmt.bindString(2, s.title)
            seriesStmt.bindString(3, s.title.lowercase())
            bindOpt(seriesStmt, 4, s.poster)
            seriesStmt.bindString(5, s.group)
            seriesStmt.bindLong(6, s.added.toLong())
            seriesStmt.bindLong(7, s.episodeCount.toLong())
            // M3U playlists list every episode up front; Xtream sends them when a series is opened.
            bindOpt(seriesStmt, 8, if (s.episodes.isEmpty()) null else episodesToJson(s.episodes))
            if (seriesStmt.executeInsert() != -1L) series++
        }

        internal fun close() {
            movieStmt.close()
            seriesStmt.close()
        }
    }

    /**
     * Replaces all films and series with what [block] writes. The new library
     * is kept only if [block] returns true; otherwise (or on an error) the old
     * one stays exactly as it was. [stamp] identifies what it was built from.
     */
    fun rebuild(stamp: String, block: (Writer) -> Boolean): Boolean {
        db.beginTransactionNonExclusive()
        val w = Writer()
        try {
            db.delete("movies", null, null)
            db.delete("series", null, null)
            if (!block(w)) return false
            setMeta(STAMP, stamp)
            db.setTransactionSuccessful()
            return true
        } finally {
            w.close()
            db.endTransaction()
            refreshInfo()
        }
    }

    /** What the library was last built from (see [rebuild]). */
    fun stamp(): String? = meta(STAMP)

    /**
     * Replaces the guide descriptions with what [block] hands to the sink it
     * is given, and returns [block]'s result. [stamp] identifies what they
     * were read from (see [descriptionsStamp]).
     */
    fun <T> replaceDescriptions(stamp: String, block: (sink: (String, Long, String) -> Unit) -> T): T {
        db.beginTransactionNonExclusive()
        val stmt = db.compileStatement("INSERT OR REPLACE INTO descs (ch, start, d) VALUES (?,?,?)")
        try {
            db.delete("descs", null, null)
            val result = block { ch, start, d ->
                stmt.clearBindings()
                stmt.bindString(1, ch)
                stmt.bindLong(2, start)
                stmt.bindString(3, d)
                stmt.executeInsert()
            }
            setMeta(DESCS, stamp)
            db.setTransactionSuccessful()
            return result
        } finally {
            stmt.close()
            db.endTransaction()
        }
    }

    /** What the saved descriptions were read from, so an unchanged guide isn't written again. */
    fun descriptionsStamp(): String? = meta(DESCS)

    /** Empties the library (no playlist any more, or a different one). */
    fun clear() {
        rebuild("") { true }
        replaceDescriptions("") { }
    }

    // ---------- reading ----------

    @Volatile var info: LibraryInfo = LibraryInfo()
        private set
    private var version = 0

    init {
        refreshInfo()
    }

    private fun refreshInfo() {
        info = try {
            LibraryInfo(
                version = ++version,
                movies = count("movies"),
                series = count("series"),
                movieGroups = groups("movies"),
                seriesGroups = groups("series"),
            )
        } catch (_: Exception) {
            LibraryInfo(version = ++version)
        }
    }

    private fun count(table: String): Int =
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** Groups in the order the provider lists them. */
    private fun groups(table: String): List<String> =
        db.rawQuery("SELECT grp FROM $table WHERE grp <> '' GROUP BY grp ORDER BY MIN(rowid)", null).use { c ->
            val out = ArrayList<String>(c.count)
            while (c.moveToNext()) out.add(c.getString(0))
            out
        }

    /** Films, newest first, optionally in one group. */
    fun movies(group: String?): Paged<Vod> = paged("movies", group, ::readMovie, MOVIE_COLS)

    /** Films in a set of allowed groups (e.g. English-only "All" view), newest first. */
    fun moviesInGroups(allowed: List<String>): Paged<Vod> = pagedIn("movies", allowed, ::readMovie, MOVIE_COLS)

    /** Series, newest first, optionally in one group (without their episodes). */
    fun series(group: String?): Paged<Series> = paged("series", group, { readSeries(it, withEpisodes = false) }, SERIES_COLS)

    /** Series in a set of allowed groups (e.g. English-only "All" view), newest first. */
    fun seriesInGroups(allowed: List<String>): Paged<Series> = pagedIn("series", allowed, { readSeries(it, withEpisodes = false) }, SERIES_COLS)

    private fun <T> pagedIn(table: String, allowed: List<String>, read: (Cursor) -> T, cols: String): Paged<T> {
        if (allowed.isEmpty() || allowed.size > 900) return paged(table, null, read, cols)
        val placeholders = allowed.joinToString(",") { "?" }
        val where = " WHERE grp IN ($placeholders)"
        val args = allowed.toTypedArray()
        val size = try {
            db.rawQuery("SELECT COUNT(*) FROM $table$where", args).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        } catch (_: Exception) {
            0
        }
        return Paged(size) { offset, limit ->
            try {
                db.rawQuery("SELECT $cols FROM $table$where ORDER BY added DESC, rowid LIMIT $limit OFFSET $offset", args)
                    .use { c -> readAll(c, read) }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    private fun <T> paged(table: String, group: String?, read: (Cursor) -> T, cols: String): Paged<T> {
        val where = if (group == null) "" else " WHERE grp = ?"
        val args = if (group == null) null else arrayOf(group)
        val size = try {
            db.rawQuery("SELECT COUNT(*) FROM $table$where", args).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        } catch (_: Exception) {
            0
        }
        return Paged(size) { offset, limit ->
            try {
                db.rawQuery("SELECT $cols FROM $table$where ORDER BY added DESC, rowid LIMIT $limit OFFSET $offset", args)
                    .use { c -> readAll(c, read) }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun recentMovies(n: Int): List<Vod> = query("SELECT $MOVIE_COLS FROM movies ORDER BY added DESC, rowid LIMIT $n", null, ::readMovie)

    fun recentEnglishMovies(n: Int): List<Vod> {
        val pool = query("SELECT $MOVIE_COLS FROM movies ORDER BY added DESC, rowid LIMIT ${(n * 30).coerceIn(250, 700)}", null, ::readMovie)
        val english = pool.filter { DisplayNames.isEnglishMedia(it.title, it.group) && NetflixTop10Parser.isHomeFriendly(it.title, it.group) }
        val explicit = english.filter { DisplayNames.hasExplicitEnglishTag(it.title, it.group) }
        return if (explicit.size >= n) explicit.take(n) else (explicit + english.filter { it !in explicit }).take(n)
    }

    fun recentSeries(n: Int): List<Series> = query("SELECT $SERIES_COLS FROM series ORDER BY added DESC, rowid LIMIT $n", null) {
        readSeries(it, withEpisodes = false)
    }

    fun recentEnglishSeries(n: Int): List<Series> {
        val pool = query("SELECT $SERIES_COLS FROM series ORDER BY added DESC, rowid LIMIT ${(n * 35).coerceIn(250, 700)}", null) {
            readSeries(it, withEpisodes = false)
        }
        val english = pool.filter { DisplayNames.isEnglishMedia(it.title, it.group) && NetflixTop10Parser.isHomeFriendly(it.title, it.group) }
        val explicit = english.filter { DisplayNames.hasExplicitEnglishTag(it.title, it.group) }
        return if (explicit.size >= n) explicit.take(n) else (explicit + english.filter { it !in explicit }).take(n)
    }

    fun searchMovies(q: String, n: Int, englishOnly: Boolean = false): List<Vod> {
        if (!englishOnly) {
            return query("SELECT $MOVIE_COLS FROM movies WHERE tl LIKE ? ESCAPE '\\' ORDER BY added DESC LIMIT $n", arrayOf(like(q)), ::readMovie)
        }
        val pool = query(
            "SELECT $MOVIE_COLS FROM movies WHERE tl LIKE ? ESCAPE '\\' ORDER BY added DESC LIMIT ${(n * 12).coerceIn(240, 600)}",
            arrayOf(like(q)),
            ::readMovie,
        )
        return pool.filter { DisplayNames.isEnglishMedia(it.title, it.group) }.take(n)
    }

    fun searchSeries(q: String, n: Int, englishOnly: Boolean = false): List<Series> {
        if (!englishOnly) {
            return query("SELECT $SERIES_COLS FROM series WHERE tl LIKE ? ESCAPE '\\' ORDER BY added DESC LIMIT $n", arrayOf(like(q))) {
                readSeries(it, withEpisodes = false)
            }
        }
        val pool = query(
            "SELECT $SERIES_COLS FROM series WHERE tl LIKE ? ESCAPE '\\' ORDER BY added DESC LIMIT ${(n * 12).coerceIn(240, 600)}",
            arrayOf(like(q)),
        ) {
            readSeries(it, withEpisodes = false)
        }
        return pool.filter { DisplayNames.isEnglishMedia(it.title, it.group) }.take(n)
    }

    /**
     * Matches up to ~20 titles in ONE single table scan (no ORDER BY sort, English-only)
     * instead of N separate full-table scans on Firestick flash storage.
     */
    fun searchMoviesBatch(queries: List<String>, perQueryCap: Int = 50): Map<String, List<Vod>> =
        searchBatch("movies", MOVIE_COLS, queries, perQueryCap, ::readMovie)

    fun searchSeriesBatch(queries: List<String>, perQueryCap: Int = 50): Map<String, List<Series>> =
        searchBatch("series", SERIES_COLS, queries, perQueryCap) { readSeries(it, withEpisodes = false) }

    private fun <T> searchBatch(
        table: String,
        cols: String,
        queries: List<String>,
        perQueryCap: Int,
        read: (Cursor) -> T,
    ): Map<String, List<T>> {
        val clean = queries.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return emptyMap()
        val lowered = clean.map { it.lowercase() }
        val shortRegex = lowered.map { q -> if (q.length <= 3) Regex("""\b${Regex.escape(q)}\b""") else null }
        val where = clean.joinToString(" OR ") { "tl LIKE ? ESCAPE '\\'" }
        val args = clean.map { like(it) }.toTypedArray()
        val buckets = Array(clean.size) { ArrayList<T>() }
        var remaining = clean.size
        try {
            db.rawQuery("SELECT $cols FROM $table WHERE $where", args).use { c ->
                while (c.moveToNext() && remaining > 0) {
                    val title = c.getString(1)
                    val grp = c.getString(3)
                    if (!DisplayNames.isEnglishMedia(title, grp)) continue
                    val tl = title.lowercase()
                    var item: T? = null
                    for (i in lowered.indices) {
                        val b = buckets[i]
                        if (b.size >= perQueryCap) continue
                        val q = lowered[i]
                        if (!tl.contains(q)) continue
                        val rx = shortRegex[i]
                        if (rx != null && !rx.containsMatchIn(tl)) continue
                        val resolved = item ?: read(c).also { item = it }
                        b.add(resolved)
                        if (b.size >= perQueryCap) remaining--
                    }
                }
            }
        } catch (_: Exception) {
        }
        val out = LinkedHashMap<String, List<T>>(clean.size)
        for (i in clean.indices) out[clean[i]] = buckets[i]
        return out
    }

    /** Films in [group] (or [allowedGroups] / all) whose title contains [q], newest first; for the phone remote. */
    fun findMovies(group: String?, q: String, allowedGroups: List<String>? = null): Paged<Vod> =
        filtered("movies", group, q, allowedGroups, MOVIE_COLS, ::readMovie)

    fun findSeries(group: String?, q: String, allowedGroups: List<String>? = null): Paged<Series> =
        filtered("series", group, q, allowedGroups, SERIES_COLS) { readSeries(it, withEpisodes = false) }

    private fun <T> filtered(
        table: String,
        group: String?,
        q: String,
        allowedGroups: List<String>?,
        cols: String,
        read: (Cursor) -> T,
    ): Paged<T> {
        val conds = ArrayList<String>()
        val args = ArrayList<String>()
        if (!group.isNullOrEmpty()) {
            conds += "grp = ?"
            args += group
        } else if (!allowedGroups.isNullOrEmpty() && allowedGroups.size <= 900) {
            conds += "grp IN (${allowedGroups.joinToString(",") { "?" }})"
            args.addAll(allowedGroups)
        }
        if (q.isNotEmpty()) { conds += "tl LIKE ? ESCAPE '\\'"; args += like(q) }
        val where = if (conds.isEmpty()) "" else " WHERE " + conds.joinToString(" AND ")
        val a = args.toTypedArray().ifEmpty { null }
        val size = try {
            db.rawQuery("SELECT COUNT(*) FROM $table$where", a).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        } catch (_: Exception) {
            0
        }
        return Paged(size) { offset, limit ->
            query("SELECT $cols FROM $table$where ORDER BY added DESC, rowid LIMIT $limit OFFSET $offset", a, read)
        }
    }

    fun movie(id: String): Vod? = query("SELECT $MOVIE_COLS FROM movies WHERE id = ?", arrayOf(id), ::readMovie).firstOrNull()

    /** One series, with its episodes if the playlist listed them. */
    fun seriesById(id: String): Series? =
        query("SELECT $SERIES_COLS, episodes FROM series WHERE id = ?", arrayOf(id)) { readSeries(it, withEpisodes = true) }.firstOrNull()

    /** The guide's description of the programme on [channelId] starting at [start], if it has one. */
    fun description(channelId: String, start: Long): String? = try {
        db.rawQuery("SELECT d FROM descs WHERE ch = ? AND start = ?", arrayOf(channelId, start.toString()))
            .use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: Exception) {
        null
    }

    // ---------- helpers ----------

    private fun <T> query(sql: String, args: Array<String>?, read: (Cursor) -> T): List<T> = try {
        db.rawQuery(sql, args).use { readAll(it, read) }
    } catch (_: Exception) {
        emptyList()
    }

    private fun <T> readAll(c: Cursor, read: (Cursor) -> T): List<T> {
        val out = ArrayList<T>(c.count)
        while (c.moveToNext()) out.add(read(c))
        return out
    }

    private fun readMovie(c: Cursor) = Vod(
        id = c.getString(0),
        title = c.getString(1),
        poster = c.getString(2),
        group = c.getString(3),
        stream = c.getString(4),
        year = c.getString(5),
        added = c.getInt(6),
    )

    private fun readSeries(c: Cursor, withEpisodes: Boolean): Series {
        val episodes = if (withEpisodes) c.getString(6)?.let(::episodesFromJson).orEmpty() else emptyList()
        return Series(
            id = c.getString(0),
            title = c.getString(1),
            poster = c.getString(2),
            group = c.getString(3),
            episodes = episodes,
            added = c.getInt(4),
            episodeCount = c.getInt(5),
        )
    }

    private fun like(q: String) =
        "%" + q.lowercase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

    private fun bindOpt(s: SQLiteStatement, i: Int, v: String?) = if (v == null) s.bindNull(i) else s.bindString(i, v)

    private fun meta(k: String): String? = try {
        db.rawQuery("SELECT v FROM meta WHERE k = ?", arrayOf(k)).use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: Exception) {
        null
    }

    private fun setMeta(k: String, v: String) {
        db.execSQL("INSERT OR REPLACE INTO meta (k, v) VALUES (?, ?)", arrayOf(k, v))
    }

    private fun episodesToJson(list: List<Episode>): String {
        val a = JSONArray()
        for (e in list) a.put(JSONArray().put(e.title).put(e.season).put(e.episode).put(e.url).put(e.still ?: ""))
        return a.toString()
    }

    private fun episodesFromJson(json: String): List<Episode> = try {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { i ->
            val e = a.optJSONArray(i) ?: return@mapNotNull null
            Episode(e.optString(0), e.optInt(1), e.optInt(2), e.optString(3), e.optString(4).ifBlank { null })
        }
    } catch (_: Exception) {
        emptyList()
    }

    private companion object {
        const val SCHEMA = 1
        const val STAMP = "catalog"
        const val DESCS = "descs"
        const val MOVIE_COLS = "id, title, poster, grp, stream, year, added"
        const val SERIES_COLS = "id, title, poster, grp, added, eps"
    }
}
