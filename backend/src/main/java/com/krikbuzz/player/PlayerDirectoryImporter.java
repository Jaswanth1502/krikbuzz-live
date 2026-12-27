package com.krikbuzz.player;

import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * Loads the bundled player directory (real names and career totals, built from Cricsheet by
 * {@code ml-service/training/player_careers.py}) into PostgreSQL. The files are streamed through COPY, so memory use
 * stays small on a 512 MB host. Runs after startup, only when the files changed since the last import, in one
 * transaction. Players keep their ids when newer files are imported; demo and admin-made players are not touched.
 */
@Component
public class PlayerDirectoryImporter {

    static final String SOURCE = "CRICSHEET";
    private static final Logger log = LoggerFactory.getLogger(PlayerDirectoryImporter.class);
    private static final String IMPORT_NAME = "players";
    private static final ClassPathResource PLAYERS = new ClassPathResource("players/players.csv.gz");
    private static final ClassPathResource CAREERS = new ClassPathResource("players/careers.csv.gz");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public PlayerDirectoryImporter(JdbcTemplate jdbc, TransactionTemplate tx,
                                   @Value("${krikbuzz.players.import-enabled}") boolean enabled) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.enabled = enabled;
    }

    /** In the background: the site must open without waiting for this, and must keep running if it fails. */
    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!enabled) return;
        Thread.ofPlatform().name("player-import").daemon().start(() -> {
            try {
                importIfChanged();
            } catch (RuntimeException e) {
                log.error("The player directory was not loaded; the next start tries again", e);
            }
        });
    }

    /** @return true if the files were imported, false if this version was already loaded */
    public boolean importIfChanged() {
        String checksum = checksum(List.of(PLAYERS, CAREERS));
        return Boolean.TRUE.equals(tx.execute(status -> {
            jdbc.query("SELECT pg_advisory_xact_lock(hashtext('player-directory-import'))", rs -> { }); // one instance at a time
            if (jdbc.queryForList("SELECT checksum FROM data_imports WHERE name = ?", String.class, IMPORT_NAME).contains(checksum)) {
                return false;
            }
            int players = load();
            jdbc.update("""
                    INSERT INTO data_imports (name, checksum) VALUES (?, ?)
                    ON CONFLICT (name) DO UPDATE SET checksum = excluded.checksum, imported_at = now()""", IMPORT_NAME, checksum);
            log.info("Player directory loaded: {} players", players);
            return true;
        }));
    }

    private int load() {
        jdbc.execute("""
                CREATE TEMP TABLE new_players (external_id text, full_name text, aliases text, gender text, country text,
                    latest_team text, career_matches int, cricinfo_id text) ON COMMIT DROP""");
        jdbc.execute("CREATE TEMP TABLE new_careers (LIKE player_careers) ON COMMIT DROP");
        jdbc.execute("ALTER TABLE new_careers DROP COLUMN player_id, ADD COLUMN external_id text");
        copy("COPY new_players FROM STDIN WITH (FORMAT csv, HEADER)", PLAYERS);
        copy("""
                COPY new_careers (external_id, format, matches, first_match, last_match, bat_innings, runs, balls, outs, fours,
                    sixes, highest, highest_not_out, hundreds, fifties, bowl_innings, bowl_balls, bowl_runs, wickets,
                    best_wickets, best_runs) FROM STDIN WITH (FORMAT csv, HEADER)""", CAREERS);
        int players = jdbc.update("""
                INSERT INTO players (external_source, external_id, full_name, aliases, gender, country, latest_team,
                                     career_matches, cricinfo_id)
                SELECT ?, external_id, full_name, aliases, gender, country, latest_team, career_matches, cricinfo_id
                FROM new_players
                ON CONFLICT (external_source, external_id) DO UPDATE SET
                    full_name = excluded.full_name, aliases = excluded.aliases, gender = excluded.gender,
                    country = excluded.country, latest_team = excluded.latest_team,
                    career_matches = excluded.career_matches, cricinfo_id = excluded.cricinfo_id, updated_at = now()""", SOURCE);
        jdbc.update("DELETE FROM player_careers");
        jdbc.update("""
                INSERT INTO player_careers (player_id, format, matches, first_match, last_match, bat_innings, runs, balls, outs,
                    fours, sixes, highest, highest_not_out, hundreds, fifties, bowl_innings, bowl_balls, bowl_runs, wickets,
                    best_wickets, best_runs)
                SELECT p.id, c.format, c.matches, c.first_match, c.last_match, c.bat_innings, c.runs, c.balls, c.outs,
                    c.fours, c.sixes, c.highest, c.highest_not_out, c.hundreds, c.fifties, c.bowl_innings, c.bowl_balls,
                    c.bowl_runs, c.wickets, c.best_wickets, c.best_runs
                FROM new_careers c JOIN players p ON p.external_source = ? AND p.external_id = c.external_id""", SOURCE);
        return players;
    }

    private void copy(String sql, ClassPathResource file) {
        jdbc.execute((ConnectionCallback<Long>) connection -> {
            CopyManager copy = connection.unwrap(PGConnection.class).getCopyAPI();
            try (InputStream in = new GZIPInputStream(file.getInputStream())) {
                return copy.copyIn(sql, in);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    private static String checksum(List<ClassPathResource> files) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            for (ClassPathResource file : files) {
                try (InputStream in = new DigestInputStream(file.getInputStream(), sha)) {
                    in.transferTo(OutputStream.nullOutputStream());
                }
            }
            return HexFormat.of().formatHex(sha.digest());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
