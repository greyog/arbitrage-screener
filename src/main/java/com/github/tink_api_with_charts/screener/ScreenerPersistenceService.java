package com.github.tink_api_with_charts.screener;

import com.github.tink_api_with_charts.screener.constant.DividendDto;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Персистентность данных скринера в SQLite:
 * <ul>
 *   <li>{@code spread_snapshot} — история рассчитанных спредов (каждый цикл обновления);</li>
 *   <li>{@code share_dividend} — вручную заполняемые дивиденды по акциям;</li>
 *   <li>{@code share_dividend_calc} — расчётные дивиденды из API с меткой времени обновления.</li>
 * </ul>
 */
@Service
public class ScreenerPersistenceService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ScreenerPersistenceService.class);

    private static final String DB_FILE = "spread_history.db";
    private static final String URL = "jdbc:sqlite:" + DB_FILE;

    private static final String SNAPSHOT_TABLE = "spread_snapshot";
    private static final String DIVIDEND_TABLE = "share_dividend";
    private static final String CALC_DIVIDEND_TABLE = "share_dividend_calc";

    @PostConstruct
    public void init() {
        createTables();
    }

    private void createTables() {
        String snapshotSql = """
            CREATE TABLE IF NOT EXISTS %s (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp DATETIME DEFAULT CURRENT_TIMESTAMP,
                share_ticker TEXT NOT NULL,
                share_lot INTEGER,
                future_ticker TEXT,
                future_lot REAL,
                share_lot_per_future REAL,
                future_margin REAL,
                share_ask REAL,
                share_value_per_future REAL,
                future_bid REAL,
                profit_factor_to_expire REAL,
                days_to_expiration INTEGER
            );
            CREATE INDEX IF NOT EXISTS idx_snapshot_timestamp ON %s(timestamp);
            CREATE INDEX IF NOT EXISTS idx_snapshot_share ON %s(share_ticker);
            """.formatted(SNAPSHOT_TABLE, SNAPSHOT_TABLE, SNAPSHOT_TABLE);

        String dividendSql = """
            CREATE TABLE IF NOT EXISTS %s (
                share_ticker TEXT PRIMARY KEY,
                dividend REAL,
                last_buy_date DATETIME,
                updated_at DATETIME
            );
            """.formatted(DIVIDEND_TABLE);

        String calcDividendSql = """
            CREATE TABLE IF NOT EXISTS %s (
                share_ticker TEXT PRIMARY KEY,
                dividend_gross REAL,
                last_buy_date DATETIME,
                updated_at DATETIME
            );
            """.formatted(CALC_DIVIDEND_TABLE);

        String[] sqls = {snapshotSql, dividendSql, calcDividendSql};
        for (String sql : sqls) {
            try (Connection conn = DriverManager.getConnection(URL)) {
                conn.createStatement().execute(sql);
            } catch (Exception e) {
                log.error("Ошибка при создании таблиц скринера", e);
            }
        }
        log.info("Таблицы скринера проверены/созданы успешно");
    }

    /**
     * Сохраняет снапшот спредов текущего цикла обновления.
     */
    public void saveSnapshot(List<SpreadInfo> spreads) {
        if (spreads == null || spreads.isEmpty()) {
            return;
        }
        String insert = """
            INSERT INTO %s(share_ticker, share_lot, future_ticker, future_lot, share_lot_per_future,
                           future_margin, share_ask, share_value_per_future, future_bid,
                           profit_factor_to_expire, days_to_expiration)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.formatted(SNAPSHOT_TABLE);
        try (Connection conn = DriverManager.getConnection(URL);
             PreparedStatement ps = conn.prepareStatement(insert)) {
            for (SpreadInfo s : spreads) {
                ps.setString(1, s.getShareTicker());
                ps.setInt(2, s.getShareLot());
                ps.setString(3, s.getFutureTicker());
                ps.setInt(4, s.getFutureLot());
                ps.setBigDecimal(5, s.getShareLotPerFuture());
                ps.setBigDecimal(6, s.getFutureMargin());
                ps.setBigDecimal(7, s.getShareAsk());
                ps.setBigDecimal(8, s.getShareValuePerFuture());
                ps.setBigDecimal(9, s.getFutureBid());
                ps.setBigDecimal(10, s.getProfitFactorToExpire());
                ps.setLong(11, s.getDaysToExpiration());
                ps.addBatch();
            }
            ps.executeBatch();
        } catch (Exception e) {
            log.error("Ошибка при сохранении снапшота скринера", e);
        }
    }

    /**
     * Загружает все вручную заполненные дивиденды: ключ — тикер акции.
     */
    public Map<String, BigDecimal> loadDividends() {
        Map<String, BigDecimal> result = new HashMap<>();
        String sql = "SELECT share_ticker, dividend FROM %s".formatted(DIVIDEND_TABLE);
        try (Connection conn = DriverManager.getConnection(URL);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                result.put(rs.getString("share_ticker"), rs.getBigDecimal("dividend"));
            }
        } catch (Exception e) {
            log.error("Ошибка при загрузке дивидендов", e);
        }
        return result;
    }

    /**
     * Сохраняет дивиденд по акции (вставка или обновление).
     */
    public void saveDividend(String shareTicker, BigDecimal dividend) {
        String sql = """
            INSERT INTO %s(share_ticker, dividend, last_buy_date, updated_at) VALUES (?, ?, ?, ?)
            ON CONFLICT(share_ticker) DO UPDATE SET dividend = excluded.dividend
            """.formatted(DIVIDEND_TABLE);
        try (Connection conn = DriverManager.getConnection(URL);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, shareTicker);
            ps.setBigDecimal(2, dividend);
            ps.executeUpdate();
        } catch (Exception e) {
            log.error("Ошибка при сохранении дивиденда для {}", shareTicker, e);
        }
    }

    /**
     * Сохраняет расчётные дивиденды из API (вставка или обновление по тикеру).
     */
    public void saveCalculatedDividends(List<DividendDto> dividends) {
        if (dividends == null || dividends.isEmpty()) {
            return;
        }
        String sql = """
            INSERT INTO %s(share_ticker, dividend_gross, last_buy_date, updated_at)
            VALUES (?, ?, ?, ?)
            ON CONFLICT(share_ticker) DO UPDATE SET
                dividend_gross = excluded.dividend_gross,
                last_buy_date = excluded.last_buy_date,
                updated_at = excluded.updated_at
            """.formatted(CALC_DIVIDEND_TABLE);
        try (Connection conn = DriverManager.getConnection(URL);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (DividendDto d : dividends) {
                ps.setString(1, d.share_ticker());
                ps.setBigDecimal(2, d.dividend());
                ps.setDate(3, d.lastBuyDate() != null ? Date.valueOf(d.lastBuyDate()) : null);
                ps.setTimestamp(4, d.updated_at() != null ? Timestamp.valueOf(d.updated_at()) : null);
                ps.addBatch();
            }
            ps.executeBatch();
        } catch (Exception e) {
            log.error("Ошибка при сохранении расчётных дивидендов", e);
        }
    }

    /**
     * Загружает расчётные дивиденды (gross): ключ — тикер акции.
     */
    public Map<String, BigDecimal> loadCalculatedDividendsMap() {
        Map<String, BigDecimal> result = new HashMap<>();
        String sql = "SELECT share_ticker, dividend_gross FROM " + CALC_DIVIDEND_TABLE;
        try (Connection conn = DriverManager.getConnection(URL);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                result.put(rs.getString("share_ticker"), rs.getBigDecimal("dividend_gross"));
            }
        } catch (Exception e) {
            log.error("Ошибка при загрузке расчётных дивидендов", e);
        }
        return result;
    }

    /**
     * Возвращает время последнего обновления расчётных дивидендов в БД (или пусто, если данных нет).
     */
    public Optional<LocalDateTime> getDividendsLastUpdated() {
        String sql = "SELECT MAX(updated_at) FROM %s".formatted(CALC_DIVIDEND_TABLE);
        try (Connection conn = DriverManager.getConnection(URL);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            if (rs.next()) {
                Timestamp ts = rs.getTimestamp(1);
                if (ts != null) {
                    return Optional.of(ts.toLocalDateTime());
                }
            }
        } catch (Exception e) {
            log.error("Ошибка при чтении времени обновления расчётных дивидендов", e);
        }
        return Optional.empty();
    }
}