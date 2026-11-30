package service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import entities.Session;
import gui.HomeWindow;

public class ClientService extends Thread {

    private final Socket socket;
    private BufferedReader entrada;
    private PrintWriter saida;
    private final UserService userService;
    private final SessionService sessionService;
    private final VagaService vagaService;
    private final VehicleService vehicleService;
    private final ParkingService parkingService;
    private final HomeWindow homeServer;

    public ClientService(Socket socket, HomeWindow gui) {
        this.socket = socket;
        this.homeServer = gui;
        this.userService = new UserService();
        this.sessionService = new SessionService();
        this.vagaService = new VagaService();
        this.vehicleService = new VehicleService();
        this.parkingService = new ParkingService();
    }

    @Override
    public void run() {
        String clientIp = socket.getInetAddress() != null
                ? socket.getInetAddress().getHostAddress()
                : "desconhecido";

        try {
            entrada = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            saida = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);

            String mensagemJson = entrada.readLine();
            JsonObject response = processRawMessage(mensagemJson, clientIp);

            if (response != null) {
                if (!response.has("data")) {
                    response.add("data", JsonNull.INSTANCE);
                }
                saida.println(response.toString());
                log("[SERVIDOR] Resposta enviada (" + clientIp + "): " + ProtocolUtils.sanitizeJsonForLog(response));
            }

        } catch (Exception e) {
            log("[ERRO] Falha inesperada ao processar requisição de " + clientIp + ": " + e.getMessage());
            JsonObject errorRes = ProtocolUtils.buildError(500, ProtocolUtils.MSG_INTERNAL_ERROR);
            if (saida != null) {
                saida.println(errorRes.toString());
            }
            log("[SERVIDOR] Resposta enviada (" + clientIp + "): " + ProtocolUtils.sanitizeJsonForLog(errorRes));
        } finally {
            try {
                if (socket != null && !socket.isClosed()) {
                    socket.close();
                }
                log("[SERVIDOR] Cliente desconectou: /" + clientIp);
            } catch (IOException e) {
                log("[ERRO] Erro ao fechar socket de " + clientIp + ": " + e.getMessage());
            }
        }
    }

    public JsonObject processRawMessage(String mensagemJson, String clientIp) {
        // 1. Requisição vazia
        if (mensagemJson == null || mensagemJson.trim().isEmpty()) {
            log("[SERVIDOR] Requisição recebida (" + clientIp + "): <vazia>");
            return ProtocolUtils.buildError(400, "Requisição vazia");
        }

        // 2. JSON malformado (parsing estrito + raiz deve ser objeto JSON)
        JsonObject requisicao;
        try {
            JsonReader reader = new JsonReader(new StringReader(mensagemJson));
            reader.setLenient(false);
            JsonElement parsed = JsonParser.parseReader(reader);
            if (parsed == null || !parsed.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT) {
                log("[SERVIDOR] Requisição recebida (" + clientIp + "): <JSON malformado>");
                return ProtocolUtils.buildError(400, "JSON malformado");
            }
            requisicao = parsed.getAsJsonObject();
        } catch (JsonSyntaxException | IOException | IllegalStateException e) {
            log("[SERVIDOR] Requisição recebida (" + clientIp + "): <JSON malformado>");
            return ProtocolUtils.buildError(400, "JSON malformado");
        }

        log("[SERVIDOR] Requisição recebida (" + clientIp + "): " + ProtocolUtils.sanitizeJsonForLog(requisicao));

        // 3. Campo method ausente, null, não-string ou vazio
        String method = ProtocolUtils.getNonBlankString(requisicao, "method");
        if (method == null) {
            return ProtocolUtils.buildError(400, "Método não informado");
        }

        // 4. Campo data ausente, null ou não é um objeto JSON
        JsonObject dataObj = ProtocolUtils.extractDataObject(requisicao);
        if (dataObj == null) {
            return ProtocolUtils.buildError(400, "O objeto data é obrigatório na requisição.");
        }

        // 5. Roteamento de operações
        JsonObject response;
        switch (method) {
            case "register":
                response = userService.register(requisicao);
                refreshUsersGui();
                break;

            case "login":
                response = userService.login(requisicao, clientIp);
                if (isSuccess(response)) {
                    String username = ProtocolUtils.getNonBlankString(dataObj, "username");
                    log("[CLIENTE] Login realizado por '" + username + "' (IP: " + clientIp
                            + ") | Sessões ativas: " + Session.getSessionUsers().size());
                }
                refreshUsersGui();
                break;

            case "logout": {
                String token = ProtocolUtils.getNonBlankString(dataObj, "token");
                String userBeforeLogout = token != null ? Session.findByToken(token) : null;
                response = userService.logout(requisicao);
                if (isSuccess(response)) {
                    String who = userBeforeLogout != null ? userBeforeLogout : "desconhecido";
                    log("[CLIENTE] Logout realizado por '" + who + "' (IP: " + clientIp
                            + ") | Sessões ativas: " + Session.getSessionUsers().size());
                }
                refreshUsersGui();
                break;
            }

            case "getuser":
                response = userService.getUser(requisicao);
                break;

            case "readusers":
                response = userService.readUsers(requisicao);
                break;

            case "updateusername":
                response = userService.updateUserName(requisicao);
                refreshUsersGui();
                break;

            case "updateuserpassword":
                response = userService.updateUserPassword(requisicao);
                break;

            case "deleteuser":
                response = userService.deleteUser(requisicao);
                refreshAllGui();
                break;

            case "createvaga":
                response = vagaService.createVaga(requisicao);
                refreshVagasGui();
                break;

            case "getvagas":
                response = vagaService.getVagas(requisicao);
                break;

            case "getavailability":
                response = vagaService.getAvailability(requisicao);
                break;

            case "updatevaga":
                response = vagaService.updateVaga(requisicao);
                refreshVagasGui();
                break;

            case "deletevaga":
                response = vagaService.deleteVaga(requisicao);
                refreshVagasGui();
                break;

            case "findvehicle":
                response = vagaService.findVehicle(requisicao);
                break;

            case "entervehicle":
                response = parkingService.enterVehicle(requisicao);
                refreshVagasAndTicketsGui();
                break;

            case "exitvehicle":
                response = parkingService.exitVehicle(requisicao);
                refreshVagasAndTicketsGui();
                break;

            case "createvehicle":
                response = vehicleService.createVehicle(requisicao);
                refreshVehiclesGui();
                break;

            case "getvehicles":
                response = vehicleService.getVehicles(requisicao);
                break;

            case "readvehicles":
                response = vehicleService.readVehicles(requisicao);
                break;

            case "getvehicle":
                response = vehicleService.getVehicle(requisicao);
                break;

            case "updatevehicle":
                response = vehicleService.updateVehicle(requisicao);
                refreshVehiclesGui();
                break;

            case "deletevehicle":
                response = vehicleService.deleteVehicle(requisicao);
                refreshVehiclesGui();
                refreshVagasGui();
                break;

            default:
                response = ProtocolUtils.buildError(404, "Método não encontrado");
                break;
        }

        return response;
    }

    private boolean isSuccess(JsonObject response) {
        if (response == null || !response.has("statusCode") || response.get("statusCode").isJsonNull()) {
            return false;
        }
        int code = response.get("statusCode").getAsInt();
        return code == 200 || code == 201;
    }

    private void refreshUsersGui() {
        if (homeServer != null) {
            homeServer.refreshUserTable(sessionService.getAllUsers());
            homeServer.refreshSessionsTable(sessionService.getAllSessionUsers());
        }
    }

    private void refreshVagasGui() {
        if (homeServer != null) {
            homeServer.refreshVagaTable(sessionService.getAllVagas());
        }
    }

    private void refreshVehiclesGui() {
        if (homeServer != null) {
            homeServer.refreshVehicleTable(sessionService.getAllVehicles());
        }
    }

    private void refreshVagasAndTicketsGui() {
        if (homeServer != null) {
            homeServer.refreshVagaTable(sessionService.getAllVagas());
            homeServer.refreshTicketTable(sessionService.getAllTickets());
        }
    }

    private void refreshAllGui() {
        if (homeServer != null) {
            homeServer.refreshUserTable(sessionService.getAllUsers());
            homeServer.refreshSessionsTable(sessionService.getAllSessionUsers());
            homeServer.refreshVagaTable(sessionService.getAllVagas());
            homeServer.refreshVehicleTable(sessionService.getAllVehicles());
            homeServer.refreshTicketTable(sessionService.getAllTickets());
        }
    }

    private void log(String message) {
        System.out.println(message);
        if (homeServer != null) {
            homeServer.appendLog(message);
        }
    }
}
