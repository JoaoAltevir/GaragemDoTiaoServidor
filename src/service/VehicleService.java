package service;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dao.BancoDados;
import dao.TicketDAO;
import dao.UserDAO;
import dao.VagaDAO;
import dao.VehicleDAO;
import entities.Session;
import entities.Ticket;
import entities.User;
import entities.Vaga;
import entities.Vehicle;

public class VehicleService {

    private final VehicleDAO vehicleDAO = new VehicleDAO();
    private final VagaDAO vagaDAO = new VagaDAO();
    private final TicketDAO ticketDAO = new TicketDAO();
    private final UserDAO userDAO = new UserDAO();
    private final UserService userService = new UserService();

    public JsonObject createVehicle(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            if (token == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = userService.getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            boolean isServerGuiAdmin = Session.SERVER_ADMIN_TOKEN.equals(token);
            if (!isServerGuiAdmin) {
                if (!"user".equalsIgnoreCase(loggedUser.getRole())) {
                    return ProtocolUtils.buildError(401,
                            "Operação não autorizada. Apenas usuários comuns podem cadastrar veículos.");
                }
                if (dataObj.has("username") || dataObj.has("ownerUsername")) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
            }

            String brand = ProtocolUtils.getNonBlankString(dataObj, "brand");
            String type = ProtocolUtils.getNonBlankString(dataObj, "type");
            String licensePlate = ProtocolUtils.getNonBlankString(dataObj, "licensePlate");
            if (brand == null || type == null || licensePlate == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String model = null;
            if (dataObj.has("model") && !dataObj.get("model").isJsonNull()) {
                JsonElement modelEl = dataObj.get("model");
                if (!modelEl.isJsonPrimitive() || !modelEl.getAsJsonPrimitive().isString()) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
                model = modelEl.getAsString().trim();
                if (model.length() > 20) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
            }

            if (!ProtocolUtils.isValidBrand(brand)
                    || !ProtocolUtils.isValidType(type)
                    || !ProtocolUtils.isValidLicensePlate(licensePlate)) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                String targetUsername = loggedUser.getUsername();
                if (isServerGuiAdmin && ProtocolUtils.hasNonBlankString(dataObj, "username")) {
                    targetUsername = ProtocolUtils.getNonBlankString(dataObj, "username");
                    User ownerUser = userDAO.getUserByUsername(targetUsername);
                    if (ownerUser == null) {
                        return ProtocolUtils.buildError(404, "Usuário proprietário não encontrado.");
                    }
                }

                Vehicle existing = vehicleDAO.getVehicleByLicensePlate(licensePlate);
                if (existing != null) {
                    return ProtocolUtils.buildError(409, "Veículo já cadastrado com esta placa.");
                }

                Vehicle vehicle = new Vehicle();
                vehicle.setBrand(brand);
                vehicle.setModel(model);
                vehicle.setType(type);
                vehicle.setLicensePlate(licensePlate);
                vehicle.setOwnerUsername(targetUsername);

                vehicleDAO.createVehicle(vehicle);
                loadAllVehicles();

                return ProtocolUtils.buildResponse(201, "Veículo criado com sucesso", JsonNull.INSTANCE);
            }

        } catch (SQLIntegrityConstraintViolationException e) {
            return ProtocolUtils.buildError(409, "Veículo já cadastrado com esta placa.");
        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject getVehicles(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            if (dataObj.has("username") || dataObj.has("ownerUsername")) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            if (token == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = userService.getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            if (!"user".equalsIgnoreCase(loggedUser.getRole())) {
                return ProtocolUtils.buildError(401,
                        "Operação não autorizada. Apenas usuários comuns podem consultar veículos próprios.");
            }

            List<Vehicle> vehicles = vehicleDAO.getVehiclesByUsername(loggedUser.getUsername());
            JsonArray dataArray = toVehicleJsonArray(vehicles);

            return ProtocolUtils.buildResponse(200, "Veículos obtidos com sucesso", dataArray);

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject readVehicles(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            if (token == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = userService.getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            if (!"admin".equalsIgnoreCase(loggedUser.getRole())) {
                return ProtocolUtils.buildError(401, "Operação permitida somente a administradores.");
            }

            List<Vehicle> vehicles = vehicleDAO.getAllVehicles();
            JsonArray dataArray = toVehicleJsonArray(vehicles);

            return ProtocolUtils.buildResponse(200, "Veículos obtidos com sucesso", dataArray);

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject getVehicle(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            if (dataObj.has("username") || dataObj.has("ownerUsername")) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            String licensePlate = ProtocolUtils.getNonBlankString(dataObj, "licensePlate");
            if (token == null || licensePlate == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = userService.getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            if (!ProtocolUtils.isValidLicensePlate(licensePlate)) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_PLATE);
            }

            Vehicle vehicle = vehicleDAO.getVehicleByLicensePlate(licensePlate);
            boolean isAdmin = "admin".equalsIgnoreCase(loggedUser.getRole());

            if (vehicle == null || (!isAdmin && !vehicle.getOwnerUsername().equals(loggedUser.getUsername()))) {
                return ProtocolUtils.buildError(404, "Veículo não encontrado.");
            }

            return ProtocolUtils.buildResponse(200, "Veículo encontrado com sucesso", toVehicleJsonObject(vehicle));

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject updateVehicle(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            String licensePlate = ProtocolUtils.getNonBlankString(dataObj, "licensePlate");
            if (token == null || licensePlate == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = userService.getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            boolean isServerGuiAdmin = Session.SERVER_ADMIN_TOKEN.equals(token);
            if (!isServerGuiAdmin) {
                if (!"user".equalsIgnoreCase(loggedUser.getRole())) {
                    return ProtocolUtils.buildError(401,
                            "Operação não autorizada. Apenas usuários comuns podem atualizar veículos.");
                }
                if (dataObj.has("username") || dataObj.has("ownerUsername")) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
            }

            if (!ProtocolUtils.isValidLicensePlate(licensePlate)) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_PLATE);
            }

            // Valida campos informados antes de qualquer escrita
            boolean hasBrand = dataObj.has("brand");
            String candidateBrand = null;
            if (hasBrand) {
                candidateBrand = ProtocolUtils.getNonBlankString(dataObj, "brand");
                if (candidateBrand == null || !ProtocolUtils.isValidBrand(candidateBrand)) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
            }

            boolean hasModel = dataObj.has("model");
            String candidateModel = null;
            if (hasModel && !dataObj.get("model").isJsonNull()) {
                JsonElement modelEl = dataObj.get("model");
                if (!modelEl.isJsonPrimitive() || !modelEl.getAsJsonPrimitive().isString()) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
                candidateModel = modelEl.getAsString().trim();
                if (candidateModel.length() > 20) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
            }

            boolean hasType = dataObj.has("type");
            String candidateType = null;
            if (hasType) {
                candidateType = ProtocolUtils.getNonBlankString(dataObj, "type");
                if (candidateType == null || !ProtocolUtils.isValidType(candidateType)) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
            }

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                try (Connection conn = BancoDados.conectar()) {
                    conn.setAutoCommit(false);
                    try {
                        Vehicle vehicle = vehicleDAO.getVehicleByLicensePlate(conn, licensePlate, true);
                        if (vehicle == null || (!isServerGuiAdmin && !vehicle.getOwnerUsername().equals(loggedUser.getUsername()))) {
                            conn.rollback();
                            return ProtocolUtils.buildError(404, "Veículo não encontrado.");
                        }

                        if (hasType && !candidateType.equalsIgnoreCase(vehicle.getType())) {
                            Vaga associatedSpot = vagaDAO.getVagaByLicensePlate(conn, vehicle.getLicensePlate(), true);
                            Ticket activeTicket = ticketDAO.getActiveTicketByLicensePlate(conn, vehicle.getLicensePlate(), true);
                            if (associatedSpot != null || activeTicket != null) {
                                conn.rollback();
                                return ProtocolUtils.buildError(409,
                                        "Veículo associado a uma vaga. Libere a vaga antes desta operação.");
                            }
                        }

                        if (hasBrand) {
                            vehicle.setBrand(candidateBrand);
                        }
                        if (hasModel) {
                            vehicle.setModel(candidateModel);
                        }
                        if (hasType) {
                            vehicle.setType(candidateType);
                        }

                        vehicleDAO.updateVehicle(conn, vehicle);
                        conn.commit();

                        loadAllVehicles();
                        return ProtocolUtils.buildResponse(200, "Veículo atualizado com sucesso", JsonNull.INSTANCE);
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

    public JsonObject deleteVehicle(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            if (dataObj.has("username") || dataObj.has("ownerUsername")) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            String licensePlate = ProtocolUtils.getNonBlankString(dataObj, "licensePlate");
            if (token == null || licensePlate == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = userService.getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            if (!ProtocolUtils.isValidLicensePlate(licensePlate)) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_PLATE);
            }

            boolean isAdmin = "admin".equalsIgnoreCase(loggedUser.getRole());

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                try (Connection conn = BancoDados.conectar()) {
                    conn.setAutoCommit(false);
                    try {
                        Vehicle vehicle = vehicleDAO.getVehicleByLicensePlate(conn, licensePlate, true);
                        if (vehicle == null || (!isAdmin && !vehicle.getOwnerUsername().equals(loggedUser.getUsername()))) {
                            conn.rollback();
                            return ProtocolUtils.buildError(404, "Veículo não encontrado.");
                        }

                        Vaga associatedSpot = vagaDAO.getVagaByLicensePlate(conn, vehicle.getLicensePlate(), true);
                        Ticket activeTicket = ticketDAO.getActiveTicketByLicensePlate(conn, vehicle.getLicensePlate(), true);
                        if (associatedSpot != null || activeTicket != null) {
                            conn.rollback();
                            return ProtocolUtils.buildError(409,
                                    "Veículo associado a uma vaga. Libere a vaga antes desta operação.");
                        }

                        vehicleDAO.deleteVehicle(conn, vehicle.getLicensePlate());
                        conn.commit();

                        loadAllVehicles();
                        return ProtocolUtils.buildResponse(200, "Veículo removido com sucesso", JsonNull.INSTANCE);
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

    public void loadAllVehicles() {
        try {
            List<Vehicle> vehicles = vehicleDAO.getAllVehicles();
            if (vehicles != null) {
                Session.setVehicles(vehicles);
            }
        } catch (Exception e) {
            System.err.println("[ERRO] Erro ao carregar veículos: " + e.getMessage());
        }
    }

    private JsonArray toVehicleJsonArray(List<Vehicle> vehicles) {
        JsonArray dataArray = new JsonArray();
        for (Vehicle v : vehicles) {
            dataArray.add(toVehicleJsonObject(v));
        }
        return dataArray;
    }

    private JsonObject toVehicleJsonObject(Vehicle vehicle) {
        JsonObject obj = new JsonObject();
        obj.addProperty("brand", vehicle.getBrand());
        if (vehicle.getModel() == null) {
            obj.add("model", JsonNull.INSTANCE);
        } else {
            obj.addProperty("model", vehicle.getModel());
        }
        obj.addProperty("type", vehicle.getType());
        obj.addProperty("licensePlate", vehicle.getLicensePlate());
        return obj;
    }
}
