package service;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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

public class ParkingService {

    private static final DateTimeFormatter ISO_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final VagaDAO vagaDAO = new VagaDAO();
    private final VehicleDAO vehicleDAO = new VehicleDAO();
    private final TicketDAO ticketDAO = new TicketDAO();
    private final UserService userService = new UserService();

    public JsonObject enterVehicle(JsonObject req) {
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

            if (!"user".equalsIgnoreCase(loggedUser.getRole())) {
                return ProtocolUtils.buildError(401, "Operação permitida apenas para usuários.");
            }

            if (!ProtocolUtils.isValidLicensePlate(licensePlate)) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_PLATE);
            }

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                try (Connection conn = BancoDados.conectar()) {
                    conn.setAutoCommit(false);
                    try {
                        Vehicle vehicle = vehicleDAO.getVehicleByLicensePlate(conn, licensePlate, true);
                        if (vehicle == null || !vehicle.getOwnerUsername().equals(loggedUser.getUsername())) {
                            conn.rollback();
                            return ProtocolUtils.buildError(404, ProtocolUtils.MSG_VEHICLE_NOT_FOUND_CHECK_PLATE);
                        }

                        Vaga existingSpot = vagaDAO.getVagaByLicensePlate(conn, vehicle.getLicensePlate(), true);
                        Ticket existingTicket = ticketDAO.getActiveTicketByLicensePlate(conn, vehicle.getLicensePlate(), true);
                        if (existingSpot != null || existingTicket != null) {
                            conn.rollback();
                            return ProtocolUtils.buildError(409, "O veículo já está estacionado.");
                        }

                        List<Vaga> availableSpots = vagaDAO.getAvailableVagas(conn, true);
                        if (availableSpots.isEmpty()) {
                            conn.rollback();
                            return ProtocolUtils.buildError(409, "Estacionamento lotado. Não há vagas disponíveis no momento.");
                        }

                        List<Vaga> compatibleSpots = new ArrayList<>();
                        for (Vaga spot : availableSpots) {
                            if (vehicle.getType().equalsIgnoreCase(spot.getType())) {
                                compatibleSpots.add(spot);
                            }
                        }

                        if (compatibleSpots.isEmpty()) {
                            conn.rollback();
                            if ("eletrico".equalsIgnoreCase(vehicle.getType())) {
                                return ProtocolUtils.buildError(409, "Não há vagas disponíveis para veículos elétricos.");
                            }
                            return ProtocolUtils.buildError(409, "Não há vagas disponíveis para veículos a combustão.");
                        }

                        compatibleSpots.sort(ProtocolUtils::compareSpotsForAllocation);
                        Vaga chosenSpot = compatibleSpots.get(0);

                        int updatedRows = vagaDAO.occupyVaga(conn, chosenSpot.getSpotName(), vehicle.getLicensePlate());
                        if (updatedRows != 1) {
                            conn.rollback();
                            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
                        }

                        String ticketId = UUID.randomUUID().toString();
                        String entryTime = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).format(ISO_FORMATTER);

                        Ticket ticket = new Ticket();
                        ticket.setTicketId(ticketId);
                        ticket.setLicensePlate(vehicle.getLicensePlate());
                        ticket.setSpotName(chosenSpot.getSpotName());
                        ticket.setFloor(chosenSpot.getFloor());
                        ticket.setType(vehicle.getType());
                        ticket.setEntryTime(entryTime);
                        ticket.setExitTime(null);
                        ticket.setDurationMinutes(null);
                        ticket.setAmount(null);
                        ticket.setActive(true);

                        ticketDAO.createTicket(conn, ticket);
                        conn.commit();

                        refreshCaches();

                        JsonObject ticketData = new JsonObject();
                        ticketData.addProperty("ticketId", ticket.getTicketId());
                        ticketData.addProperty("licensePlate", ticket.getLicensePlate());
                        ticketData.addProperty("spotName", ticket.getSpotName());
                        ticketData.addProperty("floor", ticket.getFloor());
                        ticketData.addProperty("type", ticket.getType());
                        ticketData.addProperty("entryTime", ticket.getEntryTime());

                        return ProtocolUtils.buildResponse(201, "Entrada registrada com sucesso", ticketData);
                    } catch (SQLException e) {
                        rollbackQuietly(conn);
                        throw e;
                    } finally {
                        restoreAutoCommitQuietly(conn);
                    }
                }
            }
        } catch (SQLException | IOException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public JsonObject exitVehicle(JsonObject req) {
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
            Integer durationMinutes = ProtocolUtils.getStrictInt(dataObj, "durationMinutes");
            if (token == null || licensePlate == null || durationMinutes == null) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
            }

            User loggedUser = userService.getAuthenticatedUser(token);
            if (loggedUser == null) {
                return ProtocolUtils.buildError(401, ProtocolUtils.MSG_INVALID_SESSION);
            }

            if (!ProtocolUtils.isValidLicensePlate(licensePlate)) {
                return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_PLATE);
            }

            if (durationMinutes <= 0) {
                return ProtocolUtils.buildError(400, "Tempo de permanência inválido. Informe um valor em minutos maior que zero.");
            }

            boolean isAdmin = "admin".equalsIgnoreCase(loggedUser.getRole());

            synchronized (ProtocolUtils.OPERATION_LOCK) {
                try (Connection conn = BancoDados.conectar()) {
                    conn.setAutoCommit(false);
                    try {
                        Vehicle vehicle = vehicleDAO.getVehicleByLicensePlate(conn, licensePlate, true);
                        if (vehicle == null || (!isAdmin && !vehicle.getOwnerUsername().equals(loggedUser.getUsername()))) {
                            conn.rollback();
                            return ProtocolUtils.buildError(404, ProtocolUtils.MSG_VEHICLE_NOT_FOUND_CHECK_PLATE);
                        }

                        Ticket activeTicket = ticketDAO.getActiveTicketByLicensePlate(conn, vehicle.getLicensePlate(), true);
                        Vaga parkedSpot = vagaDAO.getVagaByLicensePlate(conn, vehicle.getLicensePlate(), true);
                        if (activeTicket == null || parkedSpot == null || !"ocupada".equalsIgnoreCase(parkedSpot.getStatus())) {
                            conn.rollback();
                            return ProtocolUtils.buildError(404, ProtocolUtils.MSG_VEHICLE_NOT_PARKED);
                        }

                        LocalDateTime entryDt = LocalDateTime.parse(activeTicket.getEntryTime(), ISO_FORMATTER);
                        String exitTime = entryDt.plusMinutes(durationMinutes).format(ISO_FORMATTER);
                        BigDecimal amount = ProtocolUtils.calculateParkingFee(durationMinutes);

                        int releasedSpots = vagaDAO.releaseVagaByLicensePlate(conn, vehicle.getLicensePlate());
                        int closedTickets = ticketDAO.closeTicket(conn, activeTicket.getTicketId(), exitTime, durationMinutes, amount);
                        if (releasedSpots != 1 || closedTickets != 1) {
                            conn.rollback();
                            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
                        }

                        conn.commit();

                        refreshCaches();

                        JsonObject exitData = new JsonObject();
                        exitData.addProperty("ticketId", activeTicket.getTicketId());
                        exitData.addProperty("licensePlate", activeTicket.getLicensePlate());
                        exitData.addProperty("spotName", activeTicket.getSpotName());
                        exitData.addProperty("floor", activeTicket.getFloor());
                        exitData.addProperty("entryTime", activeTicket.getEntryTime());
                        exitData.addProperty("exitTime", exitTime);
                        exitData.addProperty("durationMinutes", durationMinutes);
                        exitData.addProperty("amount", amount);

                        return ProtocolUtils.buildResponse(200, "Saída registrada com sucesso", exitData);
                    } catch (SQLException e) {
                        rollbackQuietly(conn);
                        throw e;
                    } finally {
                        restoreAutoCommitQuietly(conn);
                    }
                }
            }
        } catch (SQLException | IOException e) {
            return ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
        } catch (Exception e) {
            return ProtocolUtils.buildError(400, ProtocolUtils.MSG_INVALID_FIELDS);
        }
    }

    public void loadAllTickets() {
        try {
            List<Ticket> tickets = ticketDAO.getAllTickets();
            if (tickets != null) {
                Session.setTickets(tickets);
            }
        } catch (Exception e) {
            System.err.println("[ERRO] Erro ao carregar tickets: " + e.getMessage());
        }
    }

    private void refreshCaches() {
        new VagaService().loadAllVagas();
        loadAllTickets();
    }

    private void rollbackQuietly(Connection conn) {
        try {
            if (conn != null) {
                conn.rollback();
            }
        } catch (SQLException ignored) {
        }
    }

    private void restoreAutoCommitQuietly(Connection conn) {
        try {
            if (conn != null) {
                conn.setAutoCommit(true);
            }
        } catch (SQLException ignored) {
        }
    }
}
