package testutil;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * Driver JDBC em memória exclusivo para testes automatizados sem dependência externa.
 * Suporta transações (commit/rollback), restrições UNIQUE/FK e injeção de falha de persistência.
 */
public class InMemoryGarageJdbcDriver implements Driver {

    public static final String URL = "jdbc:memgaragem://test";

    private static volatile boolean registered = false;
    private static volatile boolean failAllConnections = false;
    private static volatile boolean failOnTicketInsert = false;
    private static volatile boolean failOnTicketClose = false;

    private static final Object DB_LOCK = new Object();
    private static DatabaseState committedState = new DatabaseState();

    public static synchronized void register() throws SQLException {
        if (!registered) {
            DriverManager.registerDriver(new InMemoryGarageJdbcDriver());
            registered = true;
        }
    }

    public static void reset() {
        synchronized (DB_LOCK) {
            committedState = new DatabaseState();
            failAllConnections = false;
            failOnTicketInsert = false;
            failOnTicketClose = false;
        }
    }

    public static void setFailAllConnections(boolean fail) {
        failAllConnections = fail;
    }

    public static void setFailOnTicketInsert(boolean fail) {
        failOnTicketInsert = fail;
    }

    public static void setFailOnTicketClose(boolean fail) {
        failOnTicketClose = fail;
    }

    @Override
    public Connection connect(String url, Properties info) throws SQLException {
        if (!acceptsURL(url)) {
            return null;
        }
        if (failAllConnections) {
            throw new SQLException("Falha simulada de conexão ao banco de dados");
        }
        return createConnectionProxy();
    }

    @Override
    public boolean acceptsURL(String url) {
        return url != null && url.startsWith("jdbc:memgaragem:");
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
        return new DriverPropertyInfo[0];
    }

    @Override
    public int getMajorVersion() { return 1; }

    @Override
    public int getMinorVersion() { return 0; }

    @Override
    public boolean jdbcCompliant() { return false; }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException();
    }

    // ==================== STATE SNAPSHOT ====================

    private static class DatabaseState {
        Map<String, Map<String, Object>> usuarios = new LinkedHashMap<>();
        Map<String, Map<String, Object>> sessoes = new LinkedHashMap<>();
        Map<String, Map<String, Object>> veiculos = new LinkedHashMap<>();
        Map<String, Map<String, Object>> vagas = new LinkedHashMap<>();
        Map<String, Map<String, Object>> tickets = new LinkedHashMap<>();

        DatabaseState deepCopy() {
            DatabaseState copy = new DatabaseState();
            copyMap(usuarios, copy.usuarios);
            copyMap(sessoes, copy.sessoes);
            copyMap(veiculos, copy.veiculos);
            copyMap(vagas, copy.vagas);
            copyMap(tickets, copy.tickets);
            return copy;
        }

        private static void copyMap(Map<String, Map<String, Object>> src, Map<String, Map<String, Object>> dst) {
            for (Map.Entry<String, Map<String, Object>> e : src.entrySet()) {
                dst.put(e.getKey(), new LinkedHashMap<>(e.getValue()));
            }
        }
    }

    // ==================== CONNECTION PROXY ====================

    private static Connection createConnectionProxy() {
        ConnHandler handler = new ConnHandler();
        return (Connection) Proxy.newProxyInstance(
            Connection.class.getClassLoader(),
            new Class<?>[] { Connection.class },
            handler
        );
    }

    private static class ConnHandler implements InvocationHandler {
        private boolean autoCommit = true;
        private boolean closed = false;
        private DatabaseState txState = null;

        private DatabaseState activeState() {
            return autoCommit ? committedState : txState;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            switch (name) {
                case "setAutoCommit":
                    boolean ac = (Boolean) args[0];
                    synchronized (DB_LOCK) {
                        if (!ac && this.autoCommit) {
                            this.txState = committedState.deepCopy();
                        } else if (ac && !this.autoCommit) {
                            this.txState = null;
                        }
                        this.autoCommit = ac;
                    }
                    return null;
                case "getAutoCommit":
                    return autoCommit;
                case "commit":
                    synchronized (DB_LOCK) {
                        if (!autoCommit && txState != null) {
                            committedState = txState.deepCopy();
                            txState = committedState.deepCopy();
                        }
                    }
                    return null;
                case "rollback":
                    synchronized (DB_LOCK) {
                        if (!autoCommit) {
                            txState = committedState.deepCopy();
                        }
                    }
                    return null;
                case "close":
                    closed = true;
                    txState = null;
                    return null;
                case "isClosed":
                    return closed;
                case "createStatement":
                    return createStatementProxy(this, null);
                case "prepareStatement":
                    return createStatementProxy(this, (String) args[0]);
                default:
                    return defaultReturn(method.getReturnType());
            }
        }
    }

    // ==================== STATEMENT PROXY ====================

    private static PreparedStatement createStatementProxy(ConnHandler conn, String sql) {
        StmtHandler handler = new StmtHandler(conn, sql);
        return (PreparedStatement) Proxy.newProxyInstance(
            PreparedStatement.class.getClassLoader(),
            new Class<?>[] { PreparedStatement.class, Statement.class },
            handler
        );
    }

    private static class StmtHandler implements InvocationHandler {
        private final ConnHandler conn;
        private final String fixedSql;
        private final Map<Integer, Object> params = new LinkedHashMap<>();

        StmtHandler(ConnHandler conn, String fixedSql) {
            this.conn = conn;
            this.fixedSql = fixedSql;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            switch (name) {
                case "setString":
                case "setInt":
                case "setBigDecimal":
                case "setBoolean":
                case "setObject":
                    params.put((Integer) args[0], args[1]);
                    return null;
                case "setNull":
                    params.put((Integer) args[0], null);
                    return null;
                case "executeQuery": {
                    String q = (args != null && args.length > 0) ? (String) args[0] : fixedSql;
                    return executeQuery(conn, q, params);
                }
                case "executeUpdate": {
                    String q = (args != null && args.length > 0) ? (String) args[0] : fixedSql;
                    return executeUpdate(conn, q, params);
                }
                case "close":
                    return null;
                default:
                    return defaultReturn(method.getReturnType());
            }
        }
    }

    // ==================== SQL EXECUTOR ====================

    private static String normalize(String sql) {
        return sql.replaceAll("\\s+", " ").trim().toLowerCase();
    }

    private static String findKeyIgnoreCase(Map<String, Map<String, Object>> table, String key) {
        if (key == null) return null;
        if (table.containsKey(key)) return key;
        for (String k : table.keySet()) {
            if (k.equalsIgnoreCase(key)) return k;
        }
        return null;
    }

    private static ResultSet executeQuery(ConnHandler conn, String rawSql, Map<Integer, Object> p) throws SQLException {
        String sql = normalize(rawSql).replace(" for update", "");
        List<Map<String, Object>> rows = new ArrayList<>();

        synchronized (DB_LOCK) {
            DatabaseState db = conn.activeState();

            if (sql.contains("from information_schema.statistics")) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("cnt", 1);
                rows.add(r);
            } else if (sql.startsWith("select * from usuario where username = ?")) {
                String k = findKeyIgnoreCase(db.usuarios, (String) p.get(1));
                if (k != null) rows.add(new LinkedHashMap<>(db.usuarios.get(k)));
            } else if (sql.startsWith("select password from usuario where username = ?")) {
                String k = findKeyIgnoreCase(db.usuarios, (String) p.get(1));
                if (k != null) rows.add(new LinkedHashMap<>(db.usuarios.get(k)));
            } else if (sql.startsWith("select * from usuario")) {
                db.usuarios.values().stream()
                    .sorted(Comparator.comparing(m -> String.valueOf(m.get("username"))))
                    .forEach(m -> rows.add(new LinkedHashMap<>(m)));
            } else if (sql.startsWith("select username from sessao_usuario where token = ?")) {
                Map<String, Object> s = db.sessoes.get((String) p.get(1));
                if (s != null) rows.add(new LinkedHashMap<>(s));
            } else if (sql.startsWith("select * from sessao_usuario")) {
                db.sessoes.values().forEach(m -> rows.add(new LinkedHashMap<>(m)));
            } else if (sql.startsWith("select * from vaga where spot_name = ?")) {
                String k = findKeyIgnoreCase(db.vagas, (String) p.get(1));
                if (k != null) rows.add(new LinkedHashMap<>(db.vagas.get(k)));
            } else if (sql.startsWith("select * from vaga where status = 'disponivel' and license_plate is null")) {
                for (Map<String, Object> v : db.vagas.values()) {
                    if ("disponivel".equals(v.get("status")) && v.get("license_plate") == null) {
                        rows.add(new LinkedHashMap<>(v));
                    }
                }
            } else if (sql.startsWith("select * from vaga where license_plate = ?")) {
                String plate = (String) p.get(1);
                for (Map<String, Object> v : db.vagas.values()) {
                    String lp = (String) v.get("license_plate");
                    if (lp != null && lp.equalsIgnoreCase(plate)) {
                        rows.add(new LinkedHashMap<>(v));
                        break;
                    }
                }
            } else if (sql.startsWith("select * from vaga")) {
                db.vagas.values().stream()
                    .sorted(Comparator.comparingInt((Map<String, Object> m) -> (Integer) m.get("floor"))
                        .thenComparing(m -> String.valueOf(m.get("spot_name"))))
                    .forEach(m -> rows.add(new LinkedHashMap<>(m)));
            } else if (sql.startsWith("select count(*) from vaga v inner join veiculo ve")) {
                String username = (String) p.get(1);
                int count = 0;
                for (Map<String, Object> v : db.vagas.values()) {
                    String lp = (String) v.get("license_plate");
                    if (lp != null) {
                        String vk = findKeyIgnoreCase(db.veiculos, lp);
                        if (vk != null && username.equalsIgnoreCase((String) db.veiculos.get(vk).get("username"))) {
                            count++;
                        }
                    }
                }
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("cnt", count);
                rows.add(r);
            } else if (sql.startsWith("select * from veiculo where license_plate = ?")) {
                String k = findKeyIgnoreCase(db.veiculos, (String) p.get(1));
                if (k != null) rows.add(new LinkedHashMap<>(db.veiculos.get(k)));
            } else if (sql.startsWith("select * from veiculo where username = ?")) {
                String username = (String) p.get(1);
                db.veiculos.values().stream()
                    .filter(m -> username.equalsIgnoreCase((String) m.get("username")))
                    .sorted(Comparator.comparing(m -> String.valueOf(m.get("license_plate"))))
                    .forEach(m -> rows.add(new LinkedHashMap<>(m)));
            } else if (sql.startsWith("select * from veiculo")) {
                db.veiculos.values().stream()
                    .sorted(Comparator.comparing(m -> String.valueOf(m.get("license_plate"))))
                    .forEach(m -> rows.add(new LinkedHashMap<>(m)));
            } else if (sql.startsWith("select * from ticket where license_plate = ? and is_active = 1")) {
                String plate = (String) p.get(1);
                for (Map<String, Object> t : db.tickets.values()) {
                    if (Boolean.TRUE.equals(t.get("is_active"))
                            && plate.equalsIgnoreCase((String) t.get("license_plate"))) {
                        rows.add(new LinkedHashMap<>(t));
                        break;
                    }
                }
            } else if (sql.startsWith("select * from ticket where ticket_id = ?")) {
                Map<String, Object> t = db.tickets.get((String) p.get(1));
                if (t != null) rows.add(new LinkedHashMap<>(t));
            } else if (sql.startsWith("select * from ticket where license_plate = ?")) {
                String plate = (String) p.get(1);
                for (Map<String, Object> t : db.tickets.values()) {
                    if (plate.equalsIgnoreCase((String) t.get("license_plate"))) {
                        rows.add(new LinkedHashMap<>(t));
                    }
                }
            } else if (sql.startsWith("select count(*) from ticket t inner join veiculo ve")) {
                String username = (String) p.get(1);
                int count = 0;
                for (Map<String, Object> t : db.tickets.values()) {
                    if (Boolean.TRUE.equals(t.get("is_active"))) {
                        String vk = findKeyIgnoreCase(db.veiculos, (String) t.get("license_plate"));
                        if (vk != null && username.equalsIgnoreCase((String) db.veiculos.get(vk).get("username"))) {
                            count++;
                        }
                    }
                }
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("cnt", count);
                rows.add(r);
            } else if (sql.startsWith("select * from ticket")) {
                db.tickets.values().forEach(m -> rows.add(new LinkedHashMap<>(m)));
            } else {
                throw new SQLException("Query não suportada no driver de teste: " + rawSql);
            }
        }

        return createResultSetProxy(rows);
    }

    private static int executeUpdate(ConnHandler conn, String rawSql, Map<Integer, Object> p) throws SQLException {
        String sql = normalize(rawSql);

        synchronized (DB_LOCK) {
            DatabaseState db = conn.activeState();
            Timestamp now = new Timestamp(System.currentTimeMillis());

            if (sql.startsWith("create table") || sql.startsWith("alter table")) {
                return 0;
            } else if (sql.startsWith("insert into usuario")) {
                String username = (String) p.get(1);
                if (findKeyIgnoreCase(db.usuarios, username) != null) {
                    throw new SQLIntegrityConstraintViolationException("Duplicate username");
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("username", username);
                row.put("name", p.get(2));
                row.put("password", p.get(3));
                row.put("role", p.get(4));
                row.put("created_at", now);
                row.put("updated_at", null);
                db.usuarios.put(username, row);
                return 1;
            } else if (sql.startsWith("insert into sessao_usuario")) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("username", p.get(1));
                row.put("token", p.get(2));
                row.put("ip_address", p.get(3));
                row.put("created_at", now);
                db.sessoes.put((String) p.get(2), row);
                return 1;
            } else if (sql.startsWith("delete from sessao_usuario where token = ?")) {
                return db.sessoes.remove((String) p.get(1)) != null ? 1 : 0;
            } else if (sql.startsWith("delete from sessao_usuario where username = ?")) {
                String u = (String) p.get(1);
                int before = db.sessoes.size();
                db.sessoes.values().removeIf(m -> u.equalsIgnoreCase((String) m.get("username")));
                return before - db.sessoes.size();
            } else if (sql.startsWith("update usuario set name = ? where username = ?")) {
                String k = findKeyIgnoreCase(db.usuarios, (String) p.get(2));
                if (k == null) return 0;
                db.usuarios.get(k).put("name", p.get(1));
                db.usuarios.get(k).put("updated_at", now);
                return 1;
            } else if (sql.startsWith("update usuario set password = ? where username = ?")) {
                String k = findKeyIgnoreCase(db.usuarios, (String) p.get(2));
                if (k == null) return 0;
                db.usuarios.get(k).put("password", p.get(1));
                db.usuarios.get(k).put("updated_at", now);
                return 1;
            } else if (sql.startsWith("delete from veiculo where username = ?")) {
                String u = (String) p.get(1);
                int before = db.veiculos.size();
                db.veiculos.values().removeIf(m -> u.equalsIgnoreCase((String) m.get("username")));
                return before - db.veiculos.size();
            } else if (sql.startsWith("delete from usuario where username = ?")) {
                String k = findKeyIgnoreCase(db.usuarios, (String) p.get(1));
                return k != null && db.usuarios.remove(k) != null ? 1 : 0;
            } else if (sql.startsWith("insert into vaga")) {
                String spotName = (String) p.get(1);
                if (findKeyIgnoreCase(db.vagas, spotName) != null) {
                    throw new SQLIntegrityConstraintViolationException("Duplicate spot_name");
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("spot_name", spotName);
                row.put("floor", p.get(2));
                row.put("type", p.get(3));
                row.put("status", p.get(4));
                row.put("license_plate", p.get(5));
                row.put("created_at", now);
                row.put("updated_at", null);
                db.vagas.put(spotName, row);
                return 1;
            } else if (sql.startsWith("update vaga set status = 'ocupada', license_plate = ? where spot_name = ?")) {
                String plate = (String) p.get(1);
                String spotName = (String) p.get(2);
                String k = findKeyIgnoreCase(db.vagas, spotName);
                if (k == null) return 0;
                Map<String, Object> v = db.vagas.get(k);
                if (!"disponivel".equals(v.get("status")) || v.get("license_plate") != null) return 0;
                // Enforce UNIQUE license_plate across vaga
                for (Map<String, Object> other : db.vagas.values()) {
                    if (plate.equalsIgnoreCase((String) other.get("license_plate"))) {
                        throw new SQLIntegrityConstraintViolationException("Duplicate license_plate in vaga");
                    }
                }
                v.put("status", "ocupada");
                v.put("license_plate", plate);
                v.put("updated_at", now);
                return 1;
            } else if (sql.startsWith("update vaga set status = 'disponivel', license_plate = null where license_plate = ?")) {
                String plate = (String) p.get(1);
                for (Map<String, Object> v : db.vagas.values()) {
                    if (plate.equalsIgnoreCase((String) v.get("license_plate"))) {
                        v.put("status", "disponivel");
                        v.put("license_plate", null);
                        v.put("updated_at", now);
                        return 1;
                    }
                }
                return 0;
            } else if (sql.startsWith("update vaga set spot_name = ?, floor = ?, type = ?, status = ?, license_plate = ? where spot_name = ?")) {
                String newSpot = (String) p.get(1);
                String curSpot = (String) p.get(6);
                String curKey = findKeyIgnoreCase(db.vagas, curSpot);
                if (curKey == null) return 0;
                if (!newSpot.equalsIgnoreCase(curSpot) && findKeyIgnoreCase(db.vagas, newSpot) != null) {
                    throw new SQLIntegrityConstraintViolationException("Duplicate spot_name");
                }
                Map<String, Object> v = db.vagas.remove(curKey);
                v.put("spot_name", newSpot);
                v.put("floor", p.get(2));
                v.put("type", p.get(3));
                v.put("status", p.get(4));
                v.put("license_plate", p.get(5));
                v.put("updated_at", now);
                db.vagas.put(newSpot, v);
                return 1;
            } else if (sql.startsWith("delete from vaga where spot_name = ?")) {
                String k = findKeyIgnoreCase(db.vagas, (String) p.get(1));
                return k != null && db.vagas.remove(k) != null ? 1 : 0;
            } else if (sql.startsWith("insert into veiculo")) {
                String plate = (String) p.get(1);
                if (findKeyIgnoreCase(db.veiculos, plate) != null) {
                    throw new SQLIntegrityConstraintViolationException("Duplicate license_plate");
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("license_plate", plate);
                row.put("brand", p.get(2));
                row.put("model", p.get(3));
                row.put("type", p.get(4));
                row.put("username", p.get(5));
                row.put("created_at", now);
                row.put("updated_at", null);
                db.veiculos.put(plate, row);
                return 1;
            } else if (sql.startsWith("update veiculo set brand = ?, model = ?, type = ? where license_plate = ?")) {
                String k = findKeyIgnoreCase(db.veiculos, (String) p.get(4));
                if (k == null) return 0;
                Map<String, Object> v = db.veiculos.get(k);
                v.put("brand", p.get(1));
                v.put("model", p.get(2));
                v.put("type", p.get(3));
                v.put("updated_at", now);
                return 1;
            } else if (sql.startsWith("delete from veiculo where license_plate = ?")) {
                String k = findKeyIgnoreCase(db.veiculos, (String) p.get(1));
                return k != null && db.veiculos.remove(k) != null ? 1 : 0;
            } else if (sql.startsWith("insert into ticket")) {
                if (failOnTicketInsert) {
                    throw new SQLException("Falha simulada ao persistir ticket");
                }
                String ticketId = (String) p.get(1);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("ticket_id", ticketId);
                row.put("license_plate", p.get(2));
                row.put("spot_name", p.get(3));
                row.put("floor", p.get(4));
                row.put("type", p.get(5));
                row.put("entry_time", p.get(6));
                row.put("exit_time", p.get(7));
                row.put("duration_minutes", p.get(8));
                row.put("amount", p.get(9));
                row.put("is_active", p.get(10));
                row.put("created_at", now);
                row.put("updated_at", null);
                db.tickets.put(ticketId, row);
                return 1;
            } else if (sql.startsWith("update ticket set exit_time = ?, duration_minutes = ?, amount = ?, is_active = 0 where ticket_id = ? and is_active = 1")) {
                if (failOnTicketClose) {
                    throw new SQLException("Falha simulada ao encerrar ticket");
                }
                String ticketId = (String) p.get(4);
                Map<String, Object> t = db.tickets.get(ticketId);
                if (t == null || !Boolean.TRUE.equals(t.get("is_active"))) return 0;
                t.put("exit_time", p.get(1));
                t.put("duration_minutes", p.get(2));
                t.put("amount", p.get(3));
                t.put("is_active", Boolean.FALSE);
                t.put("updated_at", now);
                return 1;
            }

            throw new SQLException("Update não suportado no driver de teste: " + rawSql);
        }
    }

    // ==================== RESULTSET PROXY ====================

    private static ResultSet createResultSetProxy(List<Map<String, Object>> rows) {
        return (ResultSet) Proxy.newProxyInstance(
            ResultSet.class.getClassLoader(),
            new Class<?>[] { ResultSet.class },
            new ResultSetHandler(rows)
        );
    }

    private static class ResultSetHandler implements InvocationHandler {
        private final List<Map<String, Object>> rows;
        private int index = -1;
        private boolean lastWasNull = false;

        ResultSetHandler(List<Map<String, Object>> rows) {
            this.rows = rows;
        }

        private Object getValue(Object colArg) {
            Map<String, Object> row = rows.get(index);
            Object val;
            if (colArg instanceof Integer) {
                int pos = ((Integer) colArg) - 1;
                val = new ArrayList<>(row.values()).get(pos);
            } else {
                val = row.get(String.valueOf(colArg).toLowerCase());
            }
            lastWasNull = (val == null);
            return val;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            switch (method.getName()) {
                case "next":
                    index++;
                    return index < rows.size();
                case "wasNull":
                    return lastWasNull;
                case "getString": {
                    Object v = getValue(args[0]);
                    return v == null ? null : String.valueOf(v);
                }
                case "getInt": {
                    Object v = getValue(args[0]);
                    return v == null ? 0 : ((Number) v).intValue();
                }
                case "getBoolean": {
                    Object v = getValue(args[0]);
                    return v != null && (Boolean) v;
                }
                case "getBigDecimal": {
                    Object v = getValue(args[0]);
                    return v == null ? null : (BigDecimal) v;
                }
                case "getTimestamp": {
                    Object v = getValue(args[0]);
                    return v == null ? null : (Timestamp) v;
                }
                case "close":
                    return null;
                default:
                    return defaultReturn(method.getReturnType());
            }
        }
    }

    private static Object defaultReturn(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0.0;
        return 0;
    }
}
