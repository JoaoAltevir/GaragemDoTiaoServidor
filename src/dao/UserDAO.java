package dao;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import entities.SessionUser;
import entities.User;

public class UserDAO {

    public void register(User user) throws SQLException {
        String sql = "INSERT INTO usuario (username, name, password, role) VALUES (?, ?, ?, ?)";
        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement stmt = conn.prepareStatement(sql);
        ) {
            stmt.setString(1, user.getUsername());
            stmt.setString(2, user.getName());
            stmt.setString(3, user.getPassword());
            stmt.setString(4, user.getRole());
            stmt.executeUpdate();
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public User getUserByUsername(String username) throws SQLException {
        try (Connection conn = BancoDados.conectar()) {
            return getUserByUsername(conn, username, false);
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public User getUserByUsername(Connection conn, String username, boolean forUpdate) throws SQLException {
        String sql = "SELECT * FROM usuario WHERE username = ?" + (forUpdate ? " FOR UPDATE" : "");
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, username);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    User user = new User();
                    user.setUsername(rs.getString("username"));
                    user.setPassword(rs.getString("password"));
                    user.setName(rs.getString("name"));
                    user.setRole(rs.getString("role"));
                    user.setCreatedAt(rs.getTimestamp("created_at"));
                    user.setUpdatedAt(rs.getTimestamp("updated_at"));
                    return user;
                }
                return null;
            }
        }
    }

    public void login(String username, String token, String ipAddress) throws SQLException {
        String sql = "INSERT INTO sessao_usuario (username, token, ip_address) VALUES (?, ?, ?)";
        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement stmt = conn.prepareStatement(sql);
        ) {
            stmt.setString(1, username);
            stmt.setString(2, token);
            stmt.setString(3, ipAddress);
            stmt.executeUpdate();
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public int logout(String token) throws SQLException {
        String sql = "DELETE FROM sessao_usuario WHERE token = ?";
        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement stmt = conn.prepareStatement(sql);
        ) {
            stmt.setString(1, token);
            return stmt.executeUpdate();
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public int updateUserName(String username, String name) throws SQLException {
        String sql = "UPDATE usuario SET name = ? WHERE username = ?";
        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement st = conn.prepareStatement(sql);
        ) {
            st.setString(1, name);
            st.setString(2, username);
            return st.executeUpdate();
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar no banco", e);
        }
    }

    public void updateUserPassword(String username, String password) throws SQLException {
        String sql = "UPDATE usuario SET password = ? WHERE username = ?";
        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement st = conn.prepareStatement(sql);
        ) {
            st.setString(1, password);
            st.setString(2, username);
            st.executeUpdate();
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar no banco", e);
        }
    }

    public int deleteUser(String username) throws SQLException {
        try (Connection conn = BancoDados.conectar()) {
            conn.setAutoCommit(false);
            try {
                int rows = deleteUser(conn, username);
                conn.commit();
                return rows;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar no banco", e);
        }
    }

    public int deleteUser(Connection conn, String username) throws SQLException {
        String sqlVeiculo = "DELETE FROM veiculo WHERE username = ?";
        String sqlSessao = "DELETE FROM sessao_usuario WHERE username = ?";
        String sqlUsuario = "DELETE FROM usuario WHERE username = ?";
        try (
            PreparedStatement stmtVeiculo = conn.prepareStatement(sqlVeiculo);
            PreparedStatement stmtSessao = conn.prepareStatement(sqlSessao);
            PreparedStatement stmtUsuario = conn.prepareStatement(sqlUsuario);
        ) {
            stmtVeiculo.setString(1, username);
            stmtVeiculo.executeUpdate();

            stmtSessao.setString(1, username);
            stmtSessao.executeUpdate();

            stmtUsuario.setString(1, username);
            return stmtUsuario.executeUpdate();
        }
    }

    public String getUsernameByToken(String token) throws SQLException {
        String sql = "SELECT username FROM sessao_usuario WHERE token = ?";
        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement st = conn.prepareStatement(sql);
        ) {
            st.setString(1, token);
            try (ResultSet rs = st.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("username");
                }
                return null;
            }
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar no banco", e);
        }
    }

    public List<User> getAllUsers() throws SQLException {
        String sql = "SELECT * FROM usuario ORDER BY username ASC";
        List<User> users = new ArrayList<>();

        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement stmt = conn.prepareStatement(sql);
            ResultSet rs = stmt.executeQuery();
        ) {
            while (rs.next()) {
                User u = new User();
                u.setUsername(rs.getString("username"));
                u.setName(rs.getString("name"));
                u.setPassword(rs.getString("password"));
                u.setRole(rs.getString("role"));
                u.setCreatedAt(rs.getTimestamp("created_at"));
                u.setUpdatedAt(rs.getTimestamp("updated_at"));
                users.add(u);
            }
            return users;
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public List<SessionUser> getAllSessionUsers() throws SQLException {
        String sql = "SELECT * FROM sessao_usuario ORDER BY created_at DESC";
        List<SessionUser> users = new ArrayList<>();

        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement st = conn.prepareStatement(sql);
            ResultSet rs = st.executeQuery();
        ) {
            while (rs.next()) {
                SessionUser u = new SessionUser();
                u.setUsername(rs.getString("username"));
                u.setToken(rs.getString("token"));
                u.setIpAddress(rs.getString("ip_address"));
                users.add(u);
            }
            return users;
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }

    public String isPassword(String username) throws SQLException {
        String sql = "SELECT password FROM usuario WHERE username = ?";
        try (
            Connection conn = BancoDados.conectar();
            PreparedStatement st = conn.prepareStatement(sql);
        ) {
            st.setString(1, username);
            try (ResultSet rs = st.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("password");
                }
                return null;
            }
        } catch (SQLException e) {
            throw e;
        } catch (IOException e) {
            throw new SQLException("Erro ao conectar ao banco de dados", e);
        }
    }
}
