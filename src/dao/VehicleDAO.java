package dao;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import entities.Vehicle;

public class VehicleDAO {

    public void createVehicle(Vehicle vehicle) throws SQLException {
        String sql = "INSERT INTO veiculo (license_plate, brand, model, type, username) VALUES (?, ?, ?, ?, ?)";
        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement stmt = conn.prepareStatement(sql);
        ) {
            stmt.setString(1, vehicle.getLicensePlate());
            stmt.setString(2, vehicle.getBrand());
            if (vehicle.getModel() == null) {
                stmt.setNull(3, Types.VARCHAR);
            } else {
                stmt.setString(3, vehicle.getModel());
            }
            stmt.setString(4, vehicle.getType());
            stmt.setString(5, vehicle.getOwnerUsername());
            stmt.executeUpdate();
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public Vehicle getVehicleByLicensePlate(String licensePlate) throws SQLException {
        try (Connection conn = BancoDados.conectar()) {
            return getVehicleByLicensePlate(conn, licensePlate, false);
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public Vehicle getVehicleByLicensePlate(Connection conn, String licensePlate, boolean forUpdate) throws SQLException {
        String sql = "SELECT * FROM veiculo WHERE license_plate = ?" + (forUpdate ? " FOR UPDATE" : "");
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, licensePlate);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToVehicle(rs);
                }
                return null;
            }
        }
    }

    public List<Vehicle> getVehiclesByUsername(String username) throws SQLException {
        String sql = "SELECT * FROM veiculo WHERE username = ? ORDER BY license_plate ASC";
        List<Vehicle> vehicles = new ArrayList<>();
        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement stmt = conn.prepareStatement(sql);
        ) {
            stmt.setString(1, username);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    vehicles.add(mapResultSetToVehicle(rs));
                }
                return vehicles;
            }
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public List<Vehicle> getAllVehicles() throws SQLException {
        String sql = "SELECT * FROM veiculo ORDER BY license_plate ASC";
        List<Vehicle> vehicles = new ArrayList<>();
        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement stmt = conn.prepareStatement(sql);
            ResultSet rs = stmt.executeQuery();
        ) {
            while (rs.next()) {
                vehicles.add(mapResultSetToVehicle(rs));
            }
            return vehicles;
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public int updateVehicle(Vehicle vehicle) throws SQLException {
        try (Connection conn = BancoDados.conectar()) {
            return updateVehicle(conn, vehicle);
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public int updateVehicle(Connection conn, Vehicle vehicle) throws SQLException {
        String sql = "UPDATE veiculo SET brand = ?, model = ?, type = ? WHERE license_plate = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, vehicle.getBrand());
            if (vehicle.getModel() == null) {
                stmt.setNull(2, Types.VARCHAR);
            } else {
                stmt.setString(2, vehicle.getModel());
            }
            stmt.setString(3, vehicle.getType());
            stmt.setString(4, vehicle.getLicensePlate());
            return stmt.executeUpdate();
        }
    }

    public int deleteVehicle(String licensePlate) throws SQLException {
        try (Connection conn = BancoDados.conectar()) {
            return deleteVehicle(conn, licensePlate);
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public int deleteVehicle(Connection conn, String licensePlate) throws SQLException {
        String sqlDelete = "DELETE FROM veiculo WHERE license_plate = ?";
        try (PreparedStatement stmtDelete = conn.prepareStatement(sqlDelete)) {
            stmtDelete.setString(1, licensePlate);
            return stmtDelete.executeUpdate();
        }
    }

    private Vehicle mapResultSetToVehicle(ResultSet rs) throws SQLException {
        Vehicle vehicle = new Vehicle();
        vehicle.setLicensePlate(rs.getString("license_plate"));
        vehicle.setBrand(rs.getString("brand"));
        vehicle.setModel(rs.getString("model"));
        vehicle.setType(rs.getString("type"));
        vehicle.setOwnerUsername(rs.getString("username"));
        vehicle.setCreatedAt(rs.getTimestamp("created_at"));
        vehicle.setUpdatedAt(rs.getTimestamp("updated_at"));
        return vehicle;
    }
}
