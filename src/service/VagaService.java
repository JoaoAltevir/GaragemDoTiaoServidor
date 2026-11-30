package service;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dao.BancoDados;
import dao.TicketDAO;
import dao.VagaDAO;
import dao.VehicleDAO;
import entities.Session;
import entities.Ticket;
import entities.User;
import entities.Vaga;
import entities.Vehicle;

public class VagaService {

    private final VagaDAO vagaDAO = new VagaDAO();
    private final VehicleDAO vehicleDAO = new VehicleDAO();
    private final TicketDAO ticketDAO = new TicketDAO();
    private final UserService userService = new UserService();

    public JsonObject createVaga(JsonObject req) {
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

            String spotName = ProtocolUtils.getNonBlankString(dataObj, "spotName");
            String type = ProtocolUtils.getNonBlankString(dataObj, "type");
            Integer floor = ProtocolUtils.getStrictInt(dataObj, "floor");

            if (spotName == null || type == null || floor == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            if (!ProtocolUtils.isValidSpotName(spotName) || !ProtocolUtils.isValidType(type)) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                Vaga existing = vagaDAO.getVagaBySpotName(spotName);
                if (existing != null) {
                    return ProtocolUtils.buildError(409, "Já existe uma vaga com esse nome.");
                }

                Vaga vaga = new Vaga();
                vaga.setSpotName(spotName);
                vaga.setFloor(floor);
                vaga.setType(type);
                vaga.setStatus("disponivel");
                vaga.setLicensePlate(null);

                vagaDAO.createVaga(vaga);
                loadAllVagas();

                return ProtocolUtils.buildResponse(201, "Vaga criada com sucesso", JsonNull.INSTANCE);
            }

        } catch (SQLIntegrityConstraintViolationException e) {
            return ProtocolUtils.buildError(409, "Já existe uma vaga com esse nome.");
        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject getVagas(JsonObject req) {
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

            List<Vaga> vagas = vagaDAO.getAllVagas();
            JsonArray dataArray = new JsonArray();

            for (Vaga vaga : vagas) {
                JsonObject obj = new JsonObject();
                obj.addProperty("floor", vaga.getFloor());
                obj.addProperty("spotName", vaga.getSpotName());
                obj.addProperty("status", vaga.getStatus());
                if (vaga.getLicensePlate() == null) {
                    obj.add("licensePlate", JsonNull.INSTANCE);
                } else {
                    obj.addProperty("licensePlate", vaga.getLicensePlate());
                }
                obj.addProperty("type", vaga.getType());
                dataArray.add(obj);
            }

            return ProtocolUtils.buildResponse(200, "Vagas obtidas com sucesso", dataArray);

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject getAvailability(JsonObject req) {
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

            List<Vaga> vagas = vagaDAO.getAllVagas();
            if (vagas.isEmpty()) {
                return ProtocolUtils.buildResponse(200, "Não há vagas cadastradas no momento.", new JsonArray());
            }

            // [0]=totalSpots, [1]=availableSpots, [2]=availableEletrico, [3]=availableCombustao
            Map<Integer, int[]> byFloor = new TreeMap<>();
            int totalAvailableAllFloors = 0;

            for (Vaga vaga : vagas) {
                int[] counts = byFloor.computeIfAbsent(vaga.getFloor(), k -> new int[4]);
                counts[0]++;
                if ("disponivel".equalsIgnoreCase(vaga.getStatus())) {
                    counts[1]++;
                    totalAvailableAllFloors++;
                    if ("eletrico".equalsIgnoreCase(vaga.getType())) {
                        counts[2]++;
                    } else if ("combustao".equalsIgnoreCase(vaga.getType())) {
                        counts[3]++;
                    }
                }
            }

            JsonArray dataArray = new JsonArray();
            for (Map.Entry<Integer, int[]> entry : byFloor.entrySet()) {
                int[] counts = entry.getValue();
                JsonObject floorObj = new JsonObject();
                floorObj.addProperty("floor", entry.getKey());
                floorObj.addProperty("totalSpots", counts[0]);
                floorObj.addProperty("availableSpots", counts[1]);
                floorObj.addProperty("availableEletrico", counts[2]);
                floorObj.addProperty("availableCombustao", counts[3]);
                dataArray.add(floorObj);
            }

            String message = totalAvailableAllFloors == 0
                    ? "Não há vagas disponíveis no momento."
                    : "Vagas obtidas com sucesso";
            return ProtocolUtils.buildResponse(200, message, dataArray);

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject updateVaga(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            String spotName = ProtocolUtils.getNonBlankString(dataObj, "spotName");
            if (token == null || spotName == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = userService.getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            if (!"admin".equalsIgnoreCase(loggedUser.getRole())) {
                return ProtocolUtils.buildError(401, "Operação permitida somente a administradores");
            }

            // Na EP-3, licensePlate não pode ser vinculada manualmente via updatevaga
            if (dataObj.has("licensePlate") && !dataObj.get("licensePlate").isJsonNull()) {
                return ProtocolUtils.buildError(400,
                        "Não é possível marcar a vaga como ocupada manualmente. A ocupação é feita pela entrada do veículo.");
            }

            boolean hasNewSpotName = dataObj.has("newSpotName") && !dataObj.get("newSpotName").isJsonNull();
            boolean hasFloor = dataObj.has("floor") && !dataObj.get("floor").isJsonNull();
            boolean hasStatus = dataObj.has("status") && !dataObj.get("status").isJsonNull();

            if (!hasNewSpotName && !hasFloor && !hasStatus) {
                return ProtocolUtils.buildError(400, "Nenhuma alteração informada para a vaga.");
            }

            String newSpotName = null;
            if (hasNewSpotName) {
                newSpotName = ProtocolUtils.getNonBlankString(dataObj, "newSpotName");
                if (newSpotName == null || !ProtocolUtils.isValidSpotName(newSpotName)) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
            }

            Integer newFloor = null;
            if (hasFloor) {
                newFloor = ProtocolUtils.getStrictInt(dataObj, "floor");
                if (newFloor == null) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
            }

            String newStatus = null;
            if (hasStatus) {
                newStatus = ProtocolUtils.getNonBlankString(dataObj, "status");
                if (newStatus == null) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
                if ("ocupada".equals(newStatus)) {
                    return ProtocolUtils.buildError(400,
                            "Não é possível marcar a vaga como ocupada manualmente. A ocupação é feita pela entrada do veículo.");
                }
                if (!"disponivel".equals(newStatus) && !"fora_de_servico".equals(newStatus)) {
                    return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
                }
            }

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                try (Connection conn = BancoDados.conectar()) {
                    conn.setAutoCommit(false);
                    try {
                        Vaga vaga = vagaDAO.getVagaBySpotName(conn, spotName, true);
                        if (vaga == null) {
                            conn.rollback();
                            return ProtocolUtils.buildError(404, "Vaga não encontrada. Verifique o nome informado.");
                        }

                        if ("ocupada".equalsIgnoreCase(vaga.getStatus()) || vaga.getLicensePlate() != null) {
                            conn.rollback();
                            return ProtocolUtils.buildError(409, "A vaga está ocupada. Registre a saída do veículo antes de alterá-la.");
                        }

                        if (hasNewSpotName && !newSpotName.equals(spotName)) {
                            Vaga conflict = vagaDAO.getVagaBySpotName(conn, newSpotName, true);
                            if (conflict != null) {
                                conn.rollback();
                                return ProtocolUtils.buildError(409, "Já existe uma vaga com esse nome.");
                            }
                            vaga.setSpotName(newSpotName);
                        }

                        if (hasFloor) {
                            vaga.setFloor(newFloor);
                        }

                        if (hasStatus) {
                            vaga.setStatus(newStatus);
                        }

                        vaga.setLicensePlate(null);

                        vagaDAO.updateVaga(conn, spotName, vaga);
                        conn.commit();

                        loadAllVagas();
                        return ProtocolUtils.buildResponse(200, "Vaga atualizada com sucesso", JsonNull.INSTANCE);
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

        } catch (SQLIntegrityConstraintViolationException e) {
            return ProtocolUtils.buildError(409, "Já existe uma vaga com esse nome.");
        } catch (SQLException | IOException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject deleteVaga(JsonObject req) {
        try {
            JsonObject dataObj = ProtocolUtils.extractDataObject(req);
            if (dataObj == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            String token = ProtocolUtils.getNonBlankString(dataObj, "token");
            String spotName = ProtocolUtils.getNonBlankString(dataObj, "spotName");
            if (token == null || spotName == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = userService.getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            if (!"admin".equalsIgnoreCase(loggedUser.getRole())) {
                return ProtocolUtils.buildError(401, "Operação permitida somente a administradores.");
            }

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                try (Connection conn = BancoDados.conectar()) {
                    conn.setAutoCommit(false);
                    try {
                        Vaga vaga = vagaDAO.getVagaBySpotName(conn, spotName, true);
                        if (vaga == null) {
                            conn.rollback();
                            return ProtocolUtils.buildError(404, "Vaga não encontrada. Verifique o nome informado.");
                        }

                        if ("ocupada".equalsIgnoreCase(vaga.getStatus()) || vaga.getLicensePlate() != null) {
                            conn.rollback();
                            return ProtocolUtils.buildError(409, "Vagas ocupadas não podem ser excluídas.");
                        }

                        vagaDAO.deleteVaga(conn, spotName);
                        conn.commit();

                        loadAllVagas();
                        return ProtocolUtils.buildResponse(200, "Vaga removida com sucesso", JsonNull.INSTANCE);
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

    public JsonObject findVehicle(JsonObject req) {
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
            Vehicle vehicle = vehicleDAO.getVehicleByLicensePlate(licensePlate);
            if (vehicle == null || (!isAdmin && !vehicle.getOwnerUsername().equals(loggedUser.getUsername()))) {
                return ProtocolUtils.buildError(404, ProtocolUtils.MSG_VEHICLE_NOT_FOUND_CHECK_PLATE);
            }

            Vaga vaga = vagaDAO.getVagaByLicensePlate(vehicle.getLicensePlate());
            Ticket activeTicket = ticketDAO.getActiveTicketByLicensePlate(vehicle.getLicensePlate());
            if (vaga == null || !"ocupada".equalsIgnoreCase(vaga.getStatus()) || activeTicket == null) {
                return ProtocolUtils.buildError(404, ProtocolUtils.MSG_VEHICLE_NOT_PARKED);
            }

            JsonObject spotData = new JsonObject();
            spotData.addProperty("floor", vaga.getFloor());
            spotData.addProperty("spotName", vaga.getSpotName());
            spotData.addProperty("status", vaga.getStatus());
            spotData.addProperty("ticketId", activeTicket.getTicketId());
            spotData.addProperty("entryTime", activeTicket.getEntryTime());

            return ProtocolUtils.buildResponse(200, "Veículo localizado com sucesso", spotData);

        } catch (SQLException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public void loadAllVagas() {
        try {
            List<Vaga> vagas = vagaDAO.getAllVagas();
            if (vagas != null) {
                Session.setVagas(vagas);
            }
        } catch (Exception e) {
            System.err.println("[ERRO] Erro ao carregar vagas: " + e.getMessage());
        }
    }
}
