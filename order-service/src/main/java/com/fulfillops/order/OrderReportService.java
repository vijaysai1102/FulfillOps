package com.fulfillops.order;

import com.fulfillops.common.error.ApiException;
import com.fulfillops.order.OrderDtos.OrderReport;
import com.fulfillops.order.OrderDtos.StatusCount;
import com.fulfillops.order.OrderDtos.TrendPoint;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderReportService {

    private static final Duration MAX_RANGE = Duration.ofDays(366);
    private static final Duration HOURLY_RANGE_LIMIT = Duration.ofDays(2);

    private final JdbcTemplate jdbcTemplate;

    public OrderReportService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public OrderReport summarize(Instant from, Instant to) {
        Duration range = Duration.between(from, to);
        if (range.isNegative() || range.isZero() || range.compareTo(MAX_RANGE) > 0) {
            throw ApiException.badRequest("INVALID_RANGE", "The range must be positive and at most 366 days");
        }
        Object[] period = {Timestamp.from(from), Timestamp.from(to)};
        String bucketSize = range.compareTo(HOURLY_RANGE_LIMIT) <= 0 ? "hour" : "day";
        List<StatusCount> statusCounts = jdbcTemplate.query("""
                SELECT status, count(*) AS total FROM orders WHERE created_at >= ? AND created_at < ?
                GROUP BY status ORDER BY status
                """, (row, index) -> new StatusCount(OrderStatus.valueOf(row.getString("status")),
                row.getLong("total")), period);
        BigDecimal orderValue = jdbcTemplate.queryForObject("""
                SELECT coalesce(sum(total_amount), 0) FROM orders WHERE created_at >= ? AND created_at < ?
                AND status IN ('CONFIRMED', 'PROCESSING', 'SHIPPED', 'DELIVERED')
                """, BigDecimal.class, period);
        Map<String, Object> confirmation = jdbcTemplate.queryForMap("""
                SELECT avg(seconds)::float8 AS average,
                       percentile_cont(0.95) WITHIN GROUP (ORDER BY seconds)::float8 AS p95
                FROM (SELECT extract(epoch FROM h.created_at - o.created_at) AS seconds
                      FROM orders o JOIN order_status_history h ON h.order_id = o.id
                      WHERE h.event_type = 'InventoryReserved' AND h.to_status = 'CONFIRMED'
                        AND o.created_at >= ? AND o.created_at < ?) durations
                """, period);
        return new OrderReport(from, to, bucketSize, statusCounts.stream().mapToLong(StatusCount::count).sum(),
                orderValue, (Double) confirmation.get("average"), (Double) confirmation.get("p95"), statusCounts,
                trend(bucketSize, period));
    }

    private List<TrendPoint> trend(String bucketSize, Object[] period) {
        return jdbcTemplate.query("""
                SELECT date_trunc(?, created_at, 'UTC') AS bucket, count(*) AS created,
                       count(*) FILTER (WHERE status = 'DELIVERED') AS completed,
                       count(*) FILTER (WHERE status IN ('CANCELLED', 'FAILED')) AS unsuccessful
                FROM orders WHERE created_at >= ? AND created_at < ? GROUP BY bucket ORDER BY bucket
                """, (row, index) -> new TrendPoint(row.getTimestamp("bucket").toInstant(), row.getLong("created"),
                row.getLong("completed"), row.getLong("unsuccessful")), bucketSize, period[0], period[1]);
    }
}
