package service;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dao.BancoDados;
import dao.TicketDAO;
import dao.UserDAO;
import dao.VagaDAO;
import entities.Session;
import entities.SessionUser;
import entities.User;
import gui.HomeWindow;

public class UserService {

    private final UserDAO bancoUser = new UserDAO();
    private final VagaDAO vagaDAO = new VagaDAO();
    private final TicketDAO ticketDAO = new TicketDAO();
    private HomeWindow home;

    public UserService(HomeWindow home) {
        this.home = home;
    }

    public UserService() {}

    public void ensureDefaultAdmin() {
        synchronized (ProtocolUtils.OPERATION_LOCK) {
            try {
                User existingAdmin = bancoUser.getUserByUsername("admin");
                if (existingAdmin == null) {
                    User admin = new User();
                    admin.setName("admin");
                    admin.setUsername("admin");
                    admin.setPassword("Admin123!");
                    admin.setRole("admin");
                    bancoUser.register(admin);
                    Session.insertUser(admin);
                } else {
                    Session.insertUser(existingAdmin);
                }
            } catch (Exception e) {
                System.err.println("[ERRO] Aviso ao verificar admin padrão: " + e.getMessage());
            }
        }
    }

    public JsonObject register(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            boolean hasRole = dataObj.has("role") && !dataObj.get("role").isJsonNull();
            boolean hasToken = dataObj.has("token") && !dataObj.get("token").isJsonNull();

            String role = "user";

            if (hasRole && !hasToken) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            if (!hasRole && hasToken) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            if (hasRole && hasToken) {
                String requestedRole = ProtocolUtils.getNonBlankString(dataObj, "role");
                String token = ProtocolUtils.getNonBlankString(dataObj, "token");

                if (requestedRole == null || (!"admin".equals(requestedRole) && !"user".equals(requestedRole))) {
                    return ProtocolUtils.buildError(400, "O campo role não está no padrão esperado.");
                }

                if (token == null) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }

                User loggedUser = getAuthenticatedUser(token);
                if (loggedUser == null) {
                    return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
                }

                if (!"admin".equalsIgnoreCase(loggedUser.getRole())) {
                    if ("admin".equals(requestedRole)) {
                        return ProtocolUtils.buildError(401,
                                "Operação não autorizada. Apenas administradores podem cadastrar administradores.");
                    }
                    return ProtocolUtils.buildError(401, "Operação não autorizada");
                }

                role = requestedRole;
            }

            String name = ProtocolUtils.getExactString(dataObj, "name");
            String username = ProtocolUtils.getExactString(dataObj, "username");
            String password = ProtocolUtils.getExactString(dataObj, "password");

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                if (username != null && !username.trim().isEmpty()) {
                    User userExist = this.bancoUser.getUserByUsername(username);
                    if (userExist != null) {
                        return ProtocolUtils.buildError(409, "O username já está em uso.");
                    }
                }

                if (name == null || !validadorNome(name)) {
                    return ProtocolUtils.buildError(400, "O campo name não está no padrão esperado.");
                }

                if (username == null || !validadorUsername(username)) {
                    return ProtocolUtils.buildError(400, "O campo username não está no padrão esperado.");
                }

                if (password == null || !validadorSenha(password)) {
                    return ProtocolUtils.buildError(400, "O campo password não está no padrão esperado.");
                }

                User user = new User();
                user.setName(name);
                user.setPassword(password);
                user.setUsername(username);
                user.setRole(role);

                this.bancoUser.register(user);
                Session.insertUser(user);

                return ProtocolUtils.buildResponse(201, "Usuário criado com sucesso", JsonNull.INSTANCE);
            }

        } catch (SQLIntegrityConstraintViolationException e) {
            return ProtocolUtils.buildError(409, "O username já está em uso.");
        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject login(JsonObject req, String ipAddress) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String username = ProtocolUtils.getNonBlankString(dataObj, "username");
            String password = ProtocolUtils.getExactString(dataObj, "password");
            if (username == null || password == null || password.isEmpty()) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                User user = this.bancoUser.getUserByUsername(username);
                if (user == null || !user.getPassword().equals(password)) {
                    return ProtocolUtils.buildError(401, "Usuario ou senhas inválidos");
                }

                String token = UUID.randomUUID().toString();
                this.bancoUser.login(user.getUsername(), token, ipAddress);

                SessionUser sessionUser = new SessionUser();
                sessionUser.setUsername(user.getUsername());
                sessionUser.setToken(token);
                sessionUser.setIpAddress(ipAddress);
                Session.insertSessionUser(sessionUser);
                Session.insertUser(user);

                JsonObject data = new JsonObject();
                data.addProperty("token", token);

                return ProtocolUtils.buildResponse(200, "Login realizado com sucesso", data);
            }
        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject logout(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, "Token de autenticação não fornecido.");
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            if (token == null) {
                return ProtocolUtils.buildError(400, "Token de autenticação não fornecido.");
            }

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                String dbUsername = this.bancoUser.getUsernameByToken(token);
                boolean removedFromMemory = Session.logout(token);

                if (!removedFromMemory && dbUsername == null) {
                    return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
                }

                this.bancoUser.logout(token);
                return ProtocolUtils.buildResponse(200, "Usuário deslogado com sucesso", JsonNull.INSTANCE);
            }

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, "Token de autenticação não fornecido.");
        }
    }

    public JsonObject getUser(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            if (token == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            boolean isAdmin = "admin".equalsIgnoreCase(loggedUser.getRole());
            String usernameRequested = loggedUser.getUsername();

            String providedUsername = ProtocolUtils.getNonBlankString(dataObj, "username");
            if (providedUsername != null) {
                if (isAdmin) {
                    usernameRequested = providedUsername;
                } else if (!providedUsername.equals(loggedUser.getUsername())) {
                    return ProtocolUtils.buildError(401, "Operação não autorizada");
                }
            }

            User user = this.bancoUser.getUserByUsername(usernameRequested);
            if (user == null) {
                return ProtocolUtils.buildError(404, "Usuário não encontrado");
            }

            JsonObject userData = new JsonObject();
            userData.addProperty("name", user.getName());
            userData.addProperty("username", user.getUsername());
            userData.addProperty("role", user.getRole() != null ? user.getRole().toLowerCase() : "user");

            return ProtocolUtils.buildResponse(200, "Usuário encontrado com sucesso", userData);

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject readUsers(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            if (token == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            if (!"admin".equalsIgnoreCase(loggedUser.getRole())) {
                return ProtocolUtils.buildError(401, "Operação permitida apenas para administradores.");
            }

            List<User> users = bancoUser.getAllUsers();
            JsonArray dataArray = new JsonArray();
            for (User u : users) {
                JsonObject obj = new JsonObject();
                obj.addProperty("name", u.getName());
                obj.addProperty("username", u.getUsername());
                obj.addProperty("role", u.getRole() != null ? u.getRole().toLowerCase() : "user");
                dataArray.add(obj);
            }

            return ProtocolUtils.buildResponse(200, "Usuários obtidos com sucesso", dataArray);

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject updateUserName(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            if (token == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            String providedUsername = ProtocolUtils.getNonBlankString(dataObj, "username");
            String username = providedUsername != null ? providedUsername : loggedUser.getUsername();

            boolean isAdmin = "admin".equalsIgnoreCase(loggedUser.getRole());
            if (!isAdmin && !loggedUser.getUsername().equals(username)) {
                return ProtocolUtils.buildError(401, "Operação não autorizada");
            }

            String name = ProtocolUtils.getExactString(dataObj, "name");
            if (name == null || !validadorNome(name)) {
                return ProtocolUtils.buildError(400, "Nome do usuário fora do padrão");
            }

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                User targetUser = bancoUser.getUserByUsername(username);
                if (targetUser == null) {
                    return ProtocolUtils.buildError(404, "Usuário não encontrado");
                }

                bancoUser.updateUserName(username, name);
                Session.updateUserName(username, name);

                return ProtocolUtils.buildResponse(200, "Nome do usuário atualizado com sucesso", JsonNull.INSTANCE);
            }

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, "Nome do usuário fora do padrão");
        }
    }

    public JsonObject updateUserPassword(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            if (token == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            String providedUsername = ProtocolUtils.getNonBlankString(dataObj, "username");
            String username = providedUsername != null ? providedUsername : loggedUser.getUsername();

            boolean isServerGuiAdmin = Session.SERVER_ADMIN_TOKEN.equals(token);
            if (!isServerGuiAdmin && !loggedUser.getUsername().equals(username)) {
                return ProtocolUtils.buildError(401, "Operação não autorizada");
            }

            String oldPassword = ProtocolUtils.getExactString(dataObj, "oldPassword");
            String newPassword = ProtocolUtils.getExactString(dataObj, "newPassword");

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                User targetUser = bancoUser.getUserByUsername(username);
                if (targetUser == null) {
                    return ProtocolUtils.buildError(404, "Usuário não encontrado");
                }

                if (!isServerGuiAdmin || (oldPassword != null && !oldPassword.isEmpty())) {
                    if (oldPassword == null || oldPassword.isEmpty()) {
                        return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                    }
                    if (!oldPassword.equals(targetUser.getPassword())) {
                        return ProtocolUtils.buildError(400, "Senhas diferentes!");
                    }
                }

                if (newPassword == null || !validadorSenha(newPassword)) {
                    return ProtocolUtils.buildError(400, "Senha fora do padrão");
                }

                bancoUser.updateUserPassword(username, newPassword);
                return ProtocolUtils.buildResponse(200, "Senha atualizada com sucesso", JsonNull.INSTANCE);
            }

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, "Senha fora do padrão");
        }
    }

    public JsonObject deleteUser(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            String username = ProtocolUtils.getNonBlankString(dataObj, "username");
            if (token == null || username == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            boolean isAdmin = "admin".equalsIgnoreCase(loggedUser.getRole());
            if (!isAdmin && !loggedUser.getUsername().equals(username)) {
                return ProtocolUtils.buildError(401, "Operação não autorizada");
            }

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                try (Connection conn = BancoDados.conectar()) {
                    conn.setAutoCommit(false);
                    try {
                        User targetUser = bancoUser.getUserByUsername(conn, username, true);
                        if (targetUser == null) {
                            conn.rollback();
                            return ProtocolUtils.buildError(404, "Usuário não encontrado");
                        }

                        if (vagaDAO.hasParkedVehicleForUser(conn, username)
                                || ticketDAO.hasActiveTicketForUser(conn, username)) {
                            conn.rollback();
                            return ProtocolUtils.buildError(409,
                                    "Não é permitido excluir usuário com veículo estacionado em uma vaga.");
                        }

                        bancoUser.deleteUser(conn, username);
                        conn.commit();

                        Session.deleteUser(username);
                        new VehicleService().loadAllVehicles();

                        return ProtocolUtils.buildResponse(200, "Usuário deletado com sucesso", JsonNull.INSTANCE);
                    } catch (SQLException e) {
                        try {
                            conn.rollback();
                        } catch (SQLException ignored) {
                        }
                        throw e;
                    } finally {
                        try {
                            conn.setAutoCommit(true);
                        } catch (SQLException ignored) {
                        }
                    }
                }
            }

        } catch (SQLException | IOException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    // ==================== FUNÇÕES AUXILIARES ====================

    public User getAuthenticatedUser(String token) throws SQLException {
        if (token == null || token.isBlank()) {
            return null;
        }
        if (Session.SERVER_ADMIN_TOKEN.equals(token)) {
            User serverAdmin = new User();
            serverAdmin.setUsername("__server_admin__");
            serverAdmin.setName("Servidor Admin");
            serverAdmin.setRole("admin");
            return serverAdmin;
        }
        String username = bancoUser.getUsernameByToken(token);
        if (username == null) {
            Session.logout(token);
            return null;
        }
        return bancoUser.getUserByUsername(username);
    }

    private void getAllUsers() {
        try {
            List<User> users = bancoUser.getAllUsers();
            if (users != null) {
                Session.setUsers(users);
            }
        } catch (Exception e) {
            System.err.println("[ERRO] Erro ao carregar usuários: " + e.getMessage());
        }
    }

    private void getAllSessionUsers() {
        try {
            List<SessionUser> users = bancoUser.getAllSessionUsers();
            if (users != null) {
                Session.setSessionUsers(users);
            }
        } catch (Exception e) {
            System.err.println("[ERRO] Erro ao carregar sessões: " + e.getMessage());
        }
    }

    public void getAll() {
        try {
            BancoDados.inicializarSchema();
        } catch (Exception e) {
            System.err.println("[ERRO] Erro ao inicializar schema: " + e.getMessage());
        }
        ensureDefaultAdmin();
        SessionService session = new SessionService();
        getAllUsers();
        getAllSessionUsers();

        VagaService vagaService = new VagaService();
        vagaService.loadAllVagas();

        VehicleService vehicleService = new VehicleService();
        vehicleService.loadAllVehicles();

        ParkingService parkingService = new ParkingService();
        parkingService.loadAllTickets();

        if (this.home != null) {
            this.home.refreshUserTable(session.getAllUsers());
            this.home.refreshSessionsTable(session.getAllSessionUsers());
            this.home.refreshVagaTable(session.getAllVagas());
            this.home.refreshVehicleTable(session.getAllVehicles());
            this.home.refreshTicketTable(session.getAllTickets());
        }
    }

    private boolean validadorSenha(String password) {
        if (password == null) {
            return false;
        }
        String regex = "^(?=.*[A-Z])(?=.*[a-z])(?=.*\\d)(?=.*[#.*&%$@!()\\-_=+])[A-Za-z0-9#.*&%$@!()\\-_=+]{8,20}$";
        return password.matches(regex);
    }

    private boolean validadorNome(String name) {
        if (name == null || name.trim().isEmpty() || name.length() > 60) {
            return false;
        }
        String regex = "^[A-Za-zÀ-ÖØ-öø-ÿ ]{1,60}$";
        return name.matches(regex);
    }

    private boolean validadorUsername(String username) {
        if (username == null) {
            return false;
        }
        String regex = "^[a-z0-9._]{3,20}$";
        return username.matches(regex);
    }
}
