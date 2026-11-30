package dao;

import java.io.FileInputStream;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

public class BancoDados {

    private static volatile String propertiesPath = "database.properties";
    private static volatile boolean schemaInitialized = false;

    public static void setPropertiesPath(String path) {
        propertiesPath = (path == null || path.isBlank()) ? "database.properties" : path;
        schemaInitialized = false;
    }

    public static String getPropertiesPath() {
        return propertiesPath;
    }

    public static Connection conectar() throws SQLException, IOException {
        Properties props = carregarPropriedades();
        String url = props.getProperty("dburl");

        return DriverManager.getConnection(url, props);
    }

    public static synchronized void inicializarSchema() throws SQLException, IOException {
        if (schemaInitialized) {
            return;
        }
        try (Connection conn = conectar()) {
            String createTicketSql =
                    "CREATE TABLE IF NOT EXISTS `ticket` ("
                    + "`ticket_id` varchar(36) NOT NULL,"
                    + "`license_plate` varchar(7) NOT NULL,"
                    + "`spot_name` varchar(4) NOT NULL,"
                    + "`floor` int(11) NOT NULL,"
                    + "`type` enum('eletrico','combustao') NOT NULL,"
                    + "`entry_time` varchar(19) NOT NULL,"
                    + "`exit_time` varchar(19) DEFAULT NULL,"
                    + "`duration_minutes` int(11) DEFAULT NULL,"
                    + "`amount` decimal(10,2) DEFAULT NULL,"
                    + "`is_active` tinyint(1) NOT NULL DEFAULT 1,"
                    + "`created_at` timestamp NOT NULL DEFAULT current_timestamp(),"
                    + "`updated_at` timestamp NULL DEFAULT NULL ON UPDATE current_timestamp(),"
                    + "PRIMARY KEY (`ticket_id`),"
                    + "KEY `idx_ticket_license_plate_active` (`license_plate`, `is_active`),"
                    + "KEY `idx_ticket_spot_active` (`spot_name`, `is_active`)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci";

            try (Statement stmt = conn.createStatement()) {
                stmt.executeUpdate(createTicketSql);
            }

            // Garante índice UNIQUE não-destrutivo em vaga.license_plate (permite múltiplos NULLs e impede 1 placa em 2 vagas)
            String checkUniqueSql =
                    "SELECT COUNT(*) FROM information_schema.statistics "
                    + "WHERE table_schema = DATABASE() AND table_name = 'vaga' "
                    + "AND column_name = 'license_plate' AND non_unique = 0";
            boolean hasUniquePlate = false;
            try (PreparedStatement ps = conn.prepareStatement(checkUniqueSql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    hasUniquePlate = rs.getInt(1) > 0;
                }
            }

            if (!hasUniquePlate) {
                try (Statement stmt = conn.createStatement()) {
                    stmt.executeUpdate("ALTER TABLE `vaga` ADD UNIQUE KEY `uq_vaga_license_plate` (`license_plate`)");
                } catch (SQLException ex) {
                    System.err.println("[BancoDados] Aviso ao criar índice único em vaga.license_plate: " + ex.getMessage());
                }
            }

            schemaInitialized = true;
        }
    }

    private static Properties carregarPropriedades() throws IOException {
        try (FileInputStream propriedadesBanco = new FileInputStream(propertiesPath)) {
            Properties props = new Properties();
            props.load(propriedadesBanco);
            return props;
        }
    }
}
