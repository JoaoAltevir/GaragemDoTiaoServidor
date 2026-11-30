package dao;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import entities.Ticket;

public class TicketDAO {

    public void createTicket(Connection conn, Ticket ticket) throws SQLException {
        String sql = "INSERT INTO ticket (ticket_id, license_plate, spot_name, floor, type, entry_time, exit_time, duration_minutes, amount, is_active) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, ticket.getTicketId());
            stmt.setString(2, ticket.getLicensePlate());
            stmt.setString(3, ticket.getSpotName());
            stmt.setInt(4, ticket.getFloor());
            stmt.setString(5, ticket.getType());
            stmt.setString(6, ticket.getEntryTime());

            if (ticket.getExitTime() == null) {
                stmt.setNull(7, Types.VARCHAR);
            } else {
                stmt.setString(7, ticket.getExitTime());
            }

            if (ticket.getDurationMinutes() == null) {
                stmt.setNull(8, Types.INTEGER);
            } else {
                stmt.setInt(8, ticket.getDurationMinutes());
            }

            if (ticket.getAmount() == null) {
                stmt.setNull(9, Types.DECIMAL);
            } else {
                stmt.setBigDecimal(9, ticket.getAmount());
            }

            stmt.setBoolean(10, ticket.isActive());
            stmt.executeUpdate();
        }
    }

    public Ticket getActiveTicketByLicensePlate(String licensePlate) throws SQLException {
        try (Connection conn = BancoDados.conectar()) {
            return getActiveTicketByLicensePlate(conn, licensePlate, false);
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public Ticket getActiveTicketByLicensePlate(Connection conn, String licensePlate, boolean forUpdate) throws SQLException {
        String sql = "SELECT * FROM ticket WHERE license_plate = ? AND is_active = 1" + (forUpdate ? " FOR UPDATE" : "");
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, licensePlate);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToTicket(rs);
                }
                return null;
            }
        }
    }

    public Ticket getTicketById(String ticketId) throws SQLException {
        String sql = "SELECT * FROM ticket WHERE ticket_id = ?";
        try (Connection conn = BancoDados.conectar();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, ticketId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToTicket(rs);
                }
                return null;
            }
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public int closeTicket(Connection conn, String ticketId, String exitTime, int durationMinutes, BigDecimal amount) throws SQLException {
        String sql = "UPDATE ticket SET exit_time = ?, duration_minutes = ?, amount = ?, is_active = 0 WHERE ticket_id = ? AND is_active = 1";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, exitTime);
            stmt.setInt(2, durationMinutes);
            stmt.setBigDecimal(3, amount);
            stmt.setString(4, ticketId);
            return stmt.executeUpdate();
        }
    }

    public boolean hasActiveTicketForUser(Connection conn, String username) throws SQLException {
        String sql = "SELECT COUNT(*) FROM ticket t INNER JOIN veiculo ve ON t.license_plate = ve.license_plate WHERE ve.username = ? AND t.is_active = 1";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, username);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    public List<Ticket> getAllTickets() throws SQLException {
        String sql = "SELECT * FROM ticket ORDER BY created_at DESC, entry_time DESC";
        List<Ticket> tickets = new ArrayList<>();
        try (Connection conn = BancoDados.conectar();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                tickets.add(mapResultSetToTicket(rs));
            }
            return tickets;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public List<Ticket> getTicketsByLicensePlate(String licensePlate) throws SQLException {
        String sql = "SELECT * FROM ticket WHERE license_plate = ? ORDER BY created_at DESC";
        List<Ticket> tickets = new ArrayList<>();
        try (Connection conn = BancoDados.conectar();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, licensePlate);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    tickets.add(mapResultSetToTicket(rs));
                }
                return tickets;
            }
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    private Ticket mapResultSetToTicket(ResultSet rs) throws SQLException {
        Ticket ticket = new Ticket();
        ticket.setTicketId(rs.getString("ticket_id"));
        ticket.setLicensePlate(rs.getString("license_plate"));
        ticket.setSpotName(rs.getString("spot_name"));
        ticket.setFloor(rs.getInt("floor"));
        ticket.setType(rs.getString("type"));
        ticket.setEntryTime(rs.getString("entry_time"));
        ticket.setExitTime(rs.getString("exit_time"));
        int duration = rs.getInt("duration_minutes");
        ticket.setDurationMinutes(rs.wasNull() ? null : duration);
        ticket.setAmount(rs.getBigDecimal("amount"));
        ticket.setActive(rs.getBoolean("is_active"));
        ticket.setCreatedAt(rs.getTimestamp("created_at"));
        ticket.setUpdatedAt(rs.getTimestamp("updated_at"));
        return ticket;
    }
}
