package com.example.pettracker.repository;

import com.example.pettracker.dto.DashboardGeofence;
import com.example.pettracker.dto.MapPoint;
import com.example.pettracker.mapper.GeofenceMapper;
import com.example.pettracker.service.NeighborhoodLookupService.Address;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.io.ParseException;
import org.locationtech.jts.io.WKBReader;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Read only the authorized page and one indexed fix per pet. Never select image_data. */
@Repository
public class PetListRepository {
    private static final String PERMANENT = """
            SELECT id FROM pet WHERE owner_id = :userId
            UNION
            SELECT pet_id FROM pet_authorized_users WHERE user_id = :userId
            """;

    // Match TemporaryPetAccessService's inclusive local schedule at one instant.
    private static final String USER_PAGE = """
            WITH permanent AS (%s), grants AS (
                SELECT id, true AS permanent, true AS can_locate, true AS can_history FROM permanent
                UNION ALL
                SELECT pet_id, false, can_view_location, can_view_history FROM temporary_pet_access
                WHERE user_id = :userId AND active AND revoked_at IS NULL AND accepted_at IS NOT NULL
                  AND :now BETWEEN starts_at AND expires_at
                  AND (recurring IS NOT TRUE OR (
                      :day = ANY(string_to_array(recurring_days, ','))
                      AND :clock BETWEEN recurring_start_time AND recurring_end_time
                  ))
            )
            SELECT id, bool_or(can_locate) AS can_locate, bool_or(can_history) AS can_history,
                   bool_or(permanent) AS permanent FROM grants
            GROUP BY id ORDER BY bool_or(permanent) DESC, id
            LIMIT :size OFFSET :offset
            """.formatted(PERMANENT);

    private static final String ADMIN_PAGE = """
            SELECT id, true AS can_locate, true AS can_history, true AS permanent
            FROM pet ORDER BY id LIMIT :size OFFSET :offset
            """;

    private static final String ADDRESS = """
            l.city, l.address, l.neighborhood, l.comuna, l.neighborhood_resolved, l.neighborhood_source
            """;

    private static final String PROFILE = """
            , p.age, p.weight, p.image_content_type, p.owner_id, u.name AS owner_name
            """;

    public enum View {
        CARD(""),
        DASHBOARD(PROFILE),
        DIRECTORY(PROFILE + ", p.created_at"),
        FULL(PROFILE + ", p.created_at, p.imei, p.terminal_id, u.email AS owner_email");

        private final String columns;

        View(String columns) {
            this.columns = columns;
        }
    }

    private static final String PETS = """
            SELECT p.id, p.name, p.type, p.race, p.status %s %s
            FROM (%s) page
            JOIN pet p ON p.id = page.id
            %s
            %s
            ORDER BY page.permanent DESC, page.id
            """;

    private static final String LATEST_LOCATION = """
            LEFT JOIN LATERAL (
                SELECT latitude, longitude, city, address, neighborhood, comuna,
                       neighborhood_resolved, neighborhood_source
                FROM location WHERE page.can_locate AND pet_id = page.id
                ORDER BY timestamp DESC, id DESC LIMIT 1
            ) l ON true
            """;

    private static final String LOCATIONS = """
            SELECT p.id AS pet_id, p.name, l.id, l.latitude, l.longitude, l.timestamp,
                   l.battery_percent, l.battery_voltage %s
            FROM (%s) visible
            JOIN pet p ON p.id = visible.id
            JOIN LATERAL (
                SELECT id, latitude, longitude, timestamp, battery_percent, battery_voltage %s
                FROM location WHERE pet_id = visible.id
                ORDER BY timestamp DESC, id DESC LIMIT 1
            ) l ON true
            ORDER BY p.id
            """;

    // Permanent pets precede temporary grants. A temporary grant alone is never
    // enough to load a zone, so it cannot affect the eligible first-page IDs.
    private static final String MANAGED_PAGE = """
            SELECT p.id FROM (SELECT id FROM permanent ORDER BY id LIMIT :size OFFSET :offset) page
            JOIN pet p ON p.id = page.id WHERE p.owner_id = :userId
            """;

    // The map can also show owned and permanently shared GPS fixes beyond page one.
    // UNION removes duplicates before we load any geometry.
    private static final String DASHBOARD_GEOFENCES = """
            WITH permanent AS (%s), managed AS (%s), eligible AS (
                SELECT id FROM managed
                UNION
                SELECT p.id FROM permanent p
                JOIN LATERAL (SELECT 1 FROM location WHERE pet_id = p.id LIMIT 1) fix ON true
            )
            SELECT g.id, g.pet_id, g.type, g.center_lat, g.center_lng, g.radius_meters,
                   ST_AsBinary(g.polygon) AS polygon
            FROM eligible e JOIN geofence g ON g.pet_id = e.id
            WHERE g.enabled
            ORDER BY g.pet_id, g.id
            """;

    private final JdbcClient jdbc;

    public PetListRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Details(Integer age, Double weight, String imei, String terminalId, Instant createdAt,
                          Long ownerId, String ownerName, String ownerEmail, boolean hasImage) {}

    public record PetRow(long id, String name, String type, String race, String status, Details details,
                         Double latitude, Double longitude, Address address) {}

    public record LocationRow(MapPoint point, Address address) {}

    public record Page(long userId, boolean admin, OffsetDateTime now, int size, long offset) {
        private String sql() {
            return admin ? ADMIN_PAGE : USER_PAGE;
        }
    }

    private JdbcClient.StatementSpec queryPage(String sql, Page page) {
        JdbcClient.StatementSpec query = jdbc.sql(sql).param("size", page.size()).param("offset", page.offset());
        if (!page.admin()) {
            query.param("userId", page.userId()).param("now", page.now())
                    .param("day", page.now().getDayOfWeek().name()).param("clock", page.now().toLocalTime());
        }
        return query;
    }

    public List<Long> historyIds(Page page) {
        String sql = "SELECT id FROM (%s) page WHERE can_history".formatted(page.sql());
        return queryPage(sql, page).query(Long.class).list();
    }

    public List<PetRow> pets(Page page, View view) {
        boolean directory = view == View.DIRECTORY;
        // The directory shows only manageable pets from the same authorized page.
        String ownerFilter = page.admin() ? "" : "WHERE p.owner_id = :userId";
        String sql = PETS.formatted(view.columns, directory ? "" : ", l.latitude, l.longitude, " + ADDRESS,
                page.sql(), view == View.CARD ? "" : "LEFT JOIN users u ON u.id = p.owner_id",
                directory ? ownerFilter : LATEST_LOCATION);
        return queryPage(sql, page).query((rs, index) -> new PetRow(
                rs.getLong("id"), rs.getString("name"), rs.getString("type"), rs.getString("race"),
                rs.getString("status"), view == View.CARD ? null : details(rs, view),
                directory ? null : rs.getObject("latitude", Double.class),
                directory ? null : rs.getObject("longitude", Double.class), directory ? null : address(rs))).list();
    }

    public List<MapPoint> points(long userId) {
        return jdbc.sql(LOCATIONS.formatted("", PERMANENT, "")).param("userId", userId)
                .query((rs, index) -> point(rs)).list();
    }

    public List<DashboardGeofence> dashboardGeofences(Page page) {
        String managed = page.admin() ? ADMIN_PAGE : MANAGED_PAGE;
        var query = jdbc.sql(DASHBOARD_GEOFENCES.formatted(PERMANENT, managed))
                .param("userId", page.userId()).param("size", page.size()).param("offset", page.offset());
        // WKB preserves coordinate precision. A reader belongs to one request.
        WKBReader reader = new WKBReader();
        return query.query((rs, index) -> {
            byte[] bytes = rs.getBytes("polygon");
            try {
                return new DashboardGeofence(rs.getLong("id"), rs.getLong("pet_id"), rs.getString("type"),
                        rs.getObject("center_lat", Double.class), rs.getObject("center_lng", Double.class),
                        rs.getObject("radius_meters", Double.class),
                        bytes == null ? null : GeofenceMapper.polygonToCoordinates((Polygon) reader.read(bytes)));
            } catch (ParseException ex) {
                throw new SQLException("Invalid geofence polygon", ex);
            }
        }).list();
    }

    public List<LocationRow> locations(long userId) {
        String sql = LOCATIONS.formatted(", " + ADDRESS, PERMANENT,
                ", city, address, neighborhood, comuna, neighborhood_resolved, neighborhood_source");
        return jdbc.sql(sql).param("userId", userId)
                .query((rs, index) -> new LocationRow(point(rs), address(rs))).list();
    }

    private static MapPoint point(ResultSet rs) throws SQLException {
        LocalDateTime timestamp = rs.getObject("timestamp", LocalDateTime.class);
        return new MapPoint(rs.getLong("id"), rs.getLong("pet_id"), rs.getDouble("latitude"),
                rs.getDouble("longitude"), rs.getObject("battery_percent", Integer.class),
                rs.getObject("battery_voltage", Double.class), rs.getString("name"),
                timestamp == null ? null : DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(timestamp));
    }

    private static Address address(ResultSet rs) throws SQLException {
        return new Address(rs.getString("city"), rs.getString("address"), rs.getString("neighborhood"),
                rs.getString("comuna"), rs.getObject("neighborhood_resolved", Boolean.class),
                rs.getString("neighborhood_source"));
    }

    private static Details details(ResultSet rs, View view) throws SQLException {
        boolean full = view == View.FULL;
        OffsetDateTime created = view == View.DASHBOARD ? null : rs.getObject("created_at", OffsetDateTime.class);
        return new Details(rs.getObject("age", Integer.class), rs.getObject("weight", Double.class),
                full ? rs.getString("imei") : null, full ? rs.getString("terminal_id") : null,
                created == null ? null : created.toInstant(), rs.getObject("owner_id", Long.class),
                rs.getString("owner_name"), full ? rs.getString("owner_email") : null, rs.getString("image_content_type") != null);
    }
}
