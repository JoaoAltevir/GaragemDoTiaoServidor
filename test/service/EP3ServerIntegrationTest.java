package service;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dao.BancoDados;
import dao.TicketDAO;
import entities.Session;
import entities.Ticket;
import testutil.InMemoryGarageJdbcDriver;

public class EP3ServerIntegrationTest {

    protected static File tempPropsFile;

    @BeforeAll
    public static void setupEnvironment() throws Exception {
        InMemoryGarageJdbcDriver.register();
        tempPropsFile = File.createTempFile("garagem-test-db-", ".properties");
        tempPropsFile.deleteOnExit();

        Properties props = new Properties();
        props.setProperty("dburl", InMemoryGarageJdbcDriver.URL);
        props.setProperty("user", "test");
        props.setProperty("password", "");
        try (FileOutputStream fos = new FileOutputStream(tempPropsFile)) {
            props.store(fos, "In-memory test database config");
        }
        BancoDados.setPropertiesPath(tempPropsFile.getAbsolutePath());
    }

    @AfterAll
    public static void tearDownEnvironment() {
        BancoDados.setPropertiesPath("database.properties");
    }

    @BeforeEach
    public void resetState() throws Exception {
        InMemoryGarageJdbcDriver.reset();
        clearSessionMemory();
        startServerContext();
    }

    @AfterEach
    public void cleanupAfterTest() {
        InMemoryGarageJdbcDriver.setFailAllConnections(false);
        InMemoryGarageJdbcDriver.setFailOnTicketInsert(false);
        InMemoryGarageJdbcDriver.setFailOnTicketClose(false);
        stopServerContext();
    }

    protected void startServerContext() throws Exception {
        BancoDados.inicializarSchema();
        new UserService().ensureDefaultAdmin();
    }

    protected void stopServerContext() {
        // Sem socket aberto no modo stream em memória
    }

    protected static void clearSessionMemory() {
        Session.setUsers(new ArrayList<>());
        Session.setSessionUsers(new ArrayList<>());
        Session.setVagas(new ArrayList<>());
        Session.setVehicles(new ArrayList<>());
        Session.setTickets(new ArrayList<>());
    }

    /**
     * Executa o fluxo completo de ClientService.run() (leitura UTF-8, validação global,
     * roteamento, resposta JSON e fechamento do socket) sem depender de portas de rede.
     * Subclasses como EP3TcpIntegrationTest sobrescrevem este método para usar Socket TCP real.
     */
    protected JsonObject sendRaw(String rawLine) throws Exception {
        LocalStreamSocket socket = new LocalStreamSocket(rawLine + "\n");
        ClientService worker = new ClientService(socket, null);
        worker.run();
        assertTrue(socket.isClosed(), "ClientService deve encerrar o socket após enviar a resposta");
        String output = socket.getOutputText().trim();
        assertFalse(output.isEmpty(), "Servidor deve retornar uma resposta JSON");
        return JsonParser.parseString(output).getAsJsonObject();
    }

    protected JsonObject sendReq(String method, JsonObject data) throws Exception {
        JsonObject req = new JsonObject();
        req.addProperty("method", method);
        req.add("data", data);
        return sendRaw(req.toString());
    }

    protected String login(String username, String password) throws Exception {
        JsonObject data = new JsonObject();
        data.addProperty("username", username);
        data.addProperty("password", password);
        JsonObject res = sendReq("login", data);
        assertEquals(200, res.get("statusCode").getAsInt(), "Login deveria ter sucesso: " + res);
        return res.getAsJsonObject("data").get("token").getAsString();
    }

    protected void registerUser(String name, String username, String password) throws Exception {
        JsonObject data = new JsonObject();
        data.addProperty("name", name);
        data.addProperty("username", username);
        data.addProperty("password", password);
        JsonObject res = sendReq("register", data);
        assertEquals(201, res.get("statusCode").getAsInt(), "Registro deveria retornar 201: " + res);
    }

    protected void createVaga(String adminToken, String spotName, int floor, String type) throws Exception {
        JsonObject data = new JsonObject();
        data.addProperty("token", adminToken);
        data.addProperty("spotName", spotName);
        data.addProperty("floor", floor);
        data.addProperty("type", type);
        JsonObject res = sendReq("createvaga", data);
        assertEquals(201, res.get("statusCode").getAsInt(), "createvaga deveria retornar 201: " + res);
    }

    protected void createVehicle(String userToken, String plate, String brand, String model, String type) throws Exception {
        JsonObject data = new JsonObject();
        data.addProperty("token", userToken);
        data.addProperty("licensePlate", plate);
        data.addProperty("brand", brand);
        if (model == null) {
            data.add("model", JsonNull.INSTANCE);
        } else {
            data.addProperty("model", model);
        }
        data.addProperty("type", type);
        JsonObject res = sendReq("createvehicle", data);
        assertEquals(201, res.get("statusCode").getAsInt(), "createvehicle deveria retornar 201: " + res);
    }

    // ==================== 1. VALIDAÇÕES GLOBAIS ====================

    @Test
    public void testGlobalJsonValidations() throws Exception {
        JsonObject rEmpty = sendRaw("");
        assertEquals(400, rEmpty.get("statusCode").getAsInt());
        assertEquals("Requisição vazia", rEmpty.get("message").getAsString());
        assertTrue(rEmpty.get("data").isJsonNull());

        JsonObject rSpaces = sendRaw("    ");
        assertEquals(400, rSpaces.get("statusCode").getAsInt());
        assertEquals("Requisição vazia", rSpaces.get("message").getAsString());

        JsonObject rMalformed1 = sendRaw("{invalido}");
        assertEquals(400, rMalformed1.get("statusCode").getAsInt());
        assertEquals("JSON malformado", rMalformed1.get("message").getAsString());

        JsonObject rMalformed2 = sendRaw("\"texto\"");
        assertEquals(400, rMalformed2.get("statusCode").getAsInt());
        assertEquals("JSON malformado", rMalformed2.get("message").getAsString());

        JsonObject rMalformed3 = sendRaw("[]");
        assertEquals(400, rMalformed3.get("statusCode").getAsInt());
        assertEquals("JSON malformado", rMalformed3.get("message").getAsString());

        JsonObject rNoMethod = sendRaw("{\"data\":{}}");
        assertEquals(400, rNoMethod.get("statusCode").getAsInt());
        assertEquals("Método não informado", rNoMethod.get("message").getAsString());

        JsonObject rEmptyMethod = sendRaw("{\"method\":\"\",\"data\":{}}");
        assertEquals(400, rEmptyMethod.get("statusCode").getAsInt());
        assertEquals("Método não informado", rEmptyMethod.get("message").getAsString());

        JsonObject rNullMethod = sendRaw("{\"method\":null,\"data\":{}}");
        assertEquals(400, rNullMethod.get("statusCode").getAsInt());
        assertEquals("Método não informado", rNullMethod.get("message").getAsString());

        JsonObject rNoData = sendRaw("{\"method\":\"login\"}");
        assertEquals(400, rNoData.get("statusCode").getAsInt());
        assertEquals("O objeto data é obrigatório na requisição.", rNoData.get("message").getAsString());

        JsonObject rNullData = sendRaw("{\"method\":\"login\",\"data\":null}");
        assertEquals(400, rNullData.get("statusCode").getAsInt());
        assertEquals("O objeto data é obrigatório na requisição.", rNullData.get("message").getAsString());

        JsonObject rArrayData = sendRaw("{\"method\":\"login\",\"data\":[]}");
        assertEquals(400, rArrayData.get("statusCode").getAsInt());
        assertEquals("O objeto data é obrigatório na requisição.", rArrayData.get("message").getAsString());

        JsonObject rUnknownMethod = sendRaw("{\"method\":\"inexistente\",\"data\":{}}");
        assertEquals(404, rUnknownMethod.get("statusCode").getAsInt());
        assertEquals("Método não encontrado", rUnknownMethod.get("message").getAsString());

        JsonObject rUpperMethod = sendRaw("{\"method\":\"LOGIN\",\"data\":{}}");
        assertEquals(404, rUpperMethod.get("statusCode").getAsInt());
        assertEquals("Método não encontrado", rUpperMethod.get("message").getAsString());
    }

    // ==================== 2. READUSERS & READVEHICLES & ISOLAMENTO ====================

    @Test
    public void testReadUsersAndReadVehiclesAndUserIsolation() throws Exception {
        String adminToken = login("admin", "Admin123!");
        registerUser("Maria Silva", "maria", "Senha123!");
        registerUser("Joao Souza", "joao", "Senha123!");

        String mariaToken = login("maria", "Senha123!");
        String joaoToken = login("joao", "Senha123!");

        // readusers: user recebe 401 específico
        JsonObject reqUserReadUsers = new JsonObject();
        reqUserReadUsers.addProperty("token", mariaToken);
        JsonObject resUserReadUsers = sendReq("readusers", reqUserReadUsers);
        assertEquals(401, resUserReadUsers.get("statusCode").getAsInt());
        assertEquals("Operação permitida apenas para administradores.", resUserReadUsers.get("message").getAsString());

        // readusers: token ausente -> 400; token inválido -> 401 sessão inválida
        assertEquals(400, sendReq("readusers", new JsonObject()).get("statusCode").getAsInt());
        JsonObject invalidTokenData = new JsonObject();
        invalidTokenData.addProperty("token", UUID.randomUUID().toString());
        JsonObject resInvalidTok = sendReq("readusers", invalidTokenData);
        assertEquals(401, resInvalidTok.get("statusCode").getAsInt());
        assertEquals("Sessão inválida ou expirada. Faça login novamente.", resInvalidTok.get("message").getAsString());

        // readusers: admin recebe lista sem senhas ou tokens
        JsonObject reqAdmin = new JsonObject();
        reqAdmin.addProperty("token", adminToken);
        JsonObject resUsers = sendReq("readusers", reqAdmin);
        assertEquals(200, resUsers.get("statusCode").getAsInt());
        assertEquals("Usuários obtidos com sucesso", resUsers.get("message").getAsString());
        JsonArray usersArr = resUsers.getAsJsonArray("data");
        assertEquals(3, usersArr.size());
        for (int i = 0; i < usersArr.size(); i++) {
            JsonObject u = usersArr.get(i).getAsJsonObject();
            assertEquals(3, u.size());
            assertTrue(u.has("name"));
            assertTrue(u.has("username"));
            assertTrue(u.has("role"));
            assertFalse(u.has("password"));
            assertFalse(u.has("token"));
        }

        // readvehicles vazio inicialmente -> []
        JsonObject resEmptyVehicles = sendReq("readvehicles", reqAdmin);
        assertEquals(200, resEmptyVehicles.get("statusCode").getAsInt());
        assertEquals(0, resEmptyVehicles.getAsJsonArray("data").size());

        // Cadastro de veículos por Maria e João (incluindo model null)
        createVehicle(mariaToken, "ABC1D23", "Toyota", "Corolla", "combustao");
        createVehicle(joaoToken, "XYZ9K88", "BYD", null, "eletrico");

        // Admin não pode criar/listar próprios/atualizar veículos (401 de permissão)
        JsonObject adminCreateVeh = new JsonObject();
        adminCreateVeh.addProperty("token", adminToken);
        adminCreateVeh.addProperty("brand", "VW");
        adminCreateVeh.addProperty("model", "Gol");
        adminCreateVeh.addProperty("type", "combustao");
        adminCreateVeh.addProperty("licensePlate", "ADM1234");
        assertEquals(401, sendReq("createvehicle", adminCreateVeh).get("statusCode").getAsInt());
        assertEquals(401, sendReq("getvehicles", reqAdmin).get("statusCode").getAsInt());

        // Placa duplicada por outro usuário -> 409 sem revelar proprietário
        JsonObject dupPlate = new JsonObject();
        dupPlate.addProperty("token", joaoToken);
        dupPlate.addProperty("brand", "Honda");
        dupPlate.addProperty("model", "Civic");
        dupPlate.addProperty("type", "combustao");
        dupPlate.addProperty("licensePlate", "ABC1D23");
        JsonObject resDup = sendReq("createvehicle", dupPlate);
        assertEquals(409, resDup.get("statusCode").getAsInt());
        assertFalse(resDup.get("message").getAsString().contains("maria"));

        // Payload com ownerUsername rejeitado -> 400
        JsonObject spoofOwner = new JsonObject();
        spoofOwner.addProperty("token", mariaToken);
        spoofOwner.addProperty("brand", "Ford");
        spoofOwner.addProperty("model", "Ka");
        spoofOwner.addProperty("type", "combustao");
        spoofOwner.addProperty("licensePlate", "FRD1234");
        spoofOwner.addProperty("ownerUsername", "joao");
        assertEquals(400, sendReq("createvehicle", spoofOwner).get("statusCode").getAsInt());

        // getvehicles: Maria vê apenas o dela
        JsonObject reqMaria = new JsonObject();
        reqMaria.addProperty("token", mariaToken);
        JsonObject mariaVehicles = sendReq("getvehicles", reqMaria);
        assertEquals(200, mariaVehicles.get("statusCode").getAsInt());
        assertEquals(1, mariaVehicles.getAsJsonArray("data").size());
        assertEquals("ABC1D23", mariaVehicles.getAsJsonArray("data").get(0).getAsJsonObject().get("licensePlate").getAsString());

        // readvehicles: user recebe 401 específico
        JsonObject userReadVehicles = sendReq("readvehicles", reqMaria);
        assertEquals(401, userReadVehicles.get("statusCode").getAsInt());
        assertEquals("Operação permitida somente a administradores.", userReadVehicles.get("message").getAsString());

        // readvehicles: admin vê todos sem ownerUsername
        JsonObject allVehicles = sendReq("readvehicles", reqAdmin);
        assertEquals(200, allVehicles.get("statusCode").getAsInt());
        assertEquals("Veículos obtidos com sucesso", allVehicles.get("message").getAsString());
        JsonArray vehArr = allVehicles.getAsJsonArray("data");
        assertEquals(2, vehArr.size());
        for (int i = 0; i < vehArr.size(); i++) {
            JsonObject v = vehArr.get(i).getAsJsonObject();
            assertEquals(4, v.size());
            assertTrue(v.has("brand"));
            assertTrue(v.has("model"));
            assertTrue(v.has("type"));
            assertTrue(v.has("licensePlate"));
            assertFalse(v.has("ownerUsername"));
            assertFalse(v.has("username"));
        }

        // Isolamento: Maria não consegue ver/atualizar/excluir veículo do João
        JsonObject mariaGetJoao = new JsonObject();
        mariaGetJoao.addProperty("token", mariaToken);
        mariaGetJoao.addProperty("licensePlate", "XYZ9K88");
        assertEquals(404, sendReq("getvehicle", mariaGetJoao).get("statusCode").getAsInt());
        assertEquals(404, sendReq("deletevehicle", mariaGetJoao).get("statusCode").getAsInt());
        mariaGetJoao.addProperty("brand", "Hack");
        assertEquals(404, sendReq("updatevehicle", mariaGetJoao).get("statusCode").getAsInt());

        // Admin consegue consultar veículo do João via getvehicle
        JsonObject adminGetJoao = new JsonObject();
        adminGetJoao.addProperty("token", adminToken);
        adminGetJoao.addProperty("licensePlate", "XYZ9K88");
        JsonObject resAdminGet = sendReq("getvehicle", adminGetJoao);
        assertEquals(200, resAdminGet.get("statusCode").getAsInt());
        assertTrue(resAdminGet.getAsJsonObject("data").get("model").isJsonNull());
    }

    // ==================== 3. GETAVAILABILITY, ENTER, FIND, EXIT & COBRANÇA ====================

    @Test
    public void testGetAvailabilityAndFullParkingLifecycle() throws Exception {
        String adminToken = login("admin", "Admin123!");
        registerUser("Maria Silva", "maria", "Senha123!");
        registerUser("Carlos Dias", "carlos", "Senha123!");
        String mariaToken = login("maria", "Senha123!");
        String carlosToken = login("carlos", "Senha123!");

        // Sem vagas -> getavailability retorna 200 com []
        JsonObject reqAvail = new JsonObject();
        reqAvail.addProperty("token", mariaToken);
        JsonObject emptyAvail = sendReq("getavailability", reqAvail);
        assertEquals(200, emptyAvail.get("statusCode").getAsInt());
        assertEquals(0, emptyAvail.getAsJsonArray("data").size());

        // Cria vagas fora de ordem para testar prioridade
        createVaga(adminToken, "A1", 2, "combustao");
        createVaga(adminToken, "B1", 1, "combustao");
        createVaga(adminToken, "A10", 1, "combustao");
        createVaga(adminToken, "A2", 1, "combustao");
        createVaga(adminToken, "E1", 1, "eletrico");
        createVaga(adminToken, "M1", 2, "combustao");

        // Marca M1 como fora_de_servico via updatevaga
        JsonObject updM1 = new JsonObject();
        updM1.addProperty("token", adminToken);
        updM1.addProperty("spotName", "M1");
        updM1.addProperty("status", "fora_de_servico");
        assertEquals(200, sendReq("updatevaga", updM1).get("statusCode").getAsInt());

        // Consulta getavailability
        JsonObject availRes = sendReq("getavailability", reqAvail);
        assertEquals(200, availRes.get("statusCode").getAsInt());
        assertEquals("Vagas obtidas com sucesso", availRes.get("message").getAsString());
        JsonArray floors = availRes.getAsJsonArray("data");
        assertEquals(2, floors.size());

        JsonObject f1 = floors.get(0).getAsJsonObject();
        assertEquals(1, f1.get("floor").getAsInt());
        assertEquals(4, f1.get("totalSpots").getAsInt());
        assertEquals(4, f1.get("availableSpots").getAsInt());
        assertEquals(1, f1.get("availableEletrico").getAsInt());
        assertEquals(3, f1.get("availableCombustao").getAsInt());

        JsonObject f2 = floors.get(1).getAsJsonObject();
        assertEquals(2, f2.get("floor").getAsInt());
        assertEquals(2, f2.get("totalSpots").getAsInt());
        assertEquals(1, f2.get("availableSpots").getAsInt());
        assertEquals(0, f2.get("availableEletrico").getAsInt());
        assertEquals(1, f2.get("availableCombustao").getAsInt());

        // Cria veículos
        createVehicle(mariaToken, "CAR0001", "Toyota", "Corolla", "combustao");
        createVehicle(mariaToken, "CAR0002", "Honda", "Civic", "combustao");
        createVehicle(carlosToken, "ELE0001", "BYD", "Dolphin", "eletrico");
        createVehicle(carlosToken, "ELE0002", "Tesla", "Model 3", "eletrico");

        // Admin tentando entervehicle -> 401 específico
        JsonObject adminEnter = new JsonObject();
        adminEnter.addProperty("token", adminToken);
        adminEnter.addProperty("licensePlate", "CAR0001");
        JsonObject resAdminEnter = sendReq("entervehicle", adminEnter);
        assertEquals(401, resAdminEnter.get("statusCode").getAsInt());
        assertEquals("Operação permitida apenas para usuários.", resAdminEnter.get("message").getAsString());

        // Placa inválida -> 400
        JsonObject badPlateEnter = new JsonObject();
        badPlateEnter.addProperty("token", mariaToken);
        badPlateEnter.addProperty("licensePlate", "ABC-12");
        JsonObject resBadPlate = sendReq("entervehicle", badPlateEnter);
        assertEquals(400, resBadPlate.get("statusCode").getAsInt());
        assertEquals("Placa inválida. Verifique a placa informada.", resBadPlate.get("message").getAsString());

        // Veículo de outro usuário -> 404
        JsonObject otherEnter = new JsonObject();
        otherEnter.addProperty("token", mariaToken);
        otherEnter.addProperty("licensePlate", "ELE0001");
        JsonObject resOtherEnter = sendReq("entervehicle", otherEnter);
        assertEquals(404, resOtherEnter.get("statusCode").getAsInt());
        assertEquals("Veículo não encontrado. Verifique a placa informada.", resOtherEnter.get("message").getAsString());

        // Entrada CAR0001 -> escolhe Andar 1, vaga A2 (antes de A10, B1 e Andar 2 A1!)
        JsonObject enterCar1 = new JsonObject();
        enterCar1.addProperty("token", mariaToken);
        enterCar1.addProperty("licensePlate", "CAR0001");
        JsonObject resEnter1 = sendReq("entervehicle", enterCar1);
        assertEquals(201, resEnter1.get("statusCode").getAsInt());
        assertEquals("Entrada registrada com sucesso", resEnter1.get("message").getAsString());
        JsonObject ticket1 = resEnter1.getAsJsonObject("data");
        assertEquals("A2", ticket1.get("spotName").getAsString());
        assertEquals(1, ticket1.get("floor").getAsInt());
        assertEquals("combustao", ticket1.get("type").getAsString());
        assertEquals("CAR0001", ticket1.get("licensePlate").getAsString());
        String ticketId1 = ticket1.get("ticketId").getAsString();
        String entryTime1 = ticket1.get("entryTime").getAsString();
        assertNotNull(UUID.fromString(ticketId1));
        assertNotNull(LocalDateTime.parse(entryTime1, DateTimeFormatter.ISO_LOCAL_DATE_TIME));

        // Tentativa de entrada duplicada -> 409
        JsonObject resDupEnter = sendReq("entervehicle", enterCar1);
        assertEquals(409, resDupEnter.get("statusCode").getAsInt());
        assertEquals("O veículo já está estacionado.", resDupEnter.get("message").getAsString());

        // Entrada CAR0002 -> escolhe Andar 1, vaga A10
        JsonObject enterCar2 = new JsonObject();
        enterCar2.addProperty("token", mariaToken);
        enterCar2.addProperty("licensePlate", "CAR0002");
        JsonObject resEnter2 = sendReq("entervehicle", enterCar2);
        assertEquals(201, resEnter2.get("statusCode").getAsInt());
        assertEquals("A10", resEnter2.getAsJsonObject("data").get("spotName").getAsString());

        // Entrada ELE0001 -> escolhe E1; ELE0002 -> 409 sem vagas para elétricos
        JsonObject enterEle1 = new JsonObject();
        enterEle1.addProperty("token", carlosToken);
        enterEle1.addProperty("licensePlate", "ELE0001");
        assertEquals(201, sendReq("entervehicle", enterEle1).get("statusCode").getAsInt());

        JsonObject enterEle2 = new JsonObject();
        enterEle2.addProperty("token", carlosToken);
        enterEle2.addProperty("licensePlate", "ELE0002");
        JsonObject resNoEle = sendReq("entervehicle", enterEle2);
        assertEquals(409, resNoEle.get("statusCode").getAsInt());
        assertEquals("Não há vagas disponíveis para veículos elétricos.", resNoEle.get("message").getAsString());

        // findvehicle EP-3: Maria localiza CAR0001 com ticketId e entryTime
        JsonObject findCar1 = new JsonObject();
        findCar1.addProperty("token", mariaToken);
        findCar1.addProperty("licensePlate", "CAR0001");
        JsonObject resFind1 = sendReq("findvehicle", findCar1);
        assertEquals(200, resFind1.get("statusCode").getAsInt());
        assertEquals("Veículo localizado com sucesso", resFind1.get("message").getAsString());
        JsonObject findData = resFind1.getAsJsonObject("data");
        assertEquals(1, findData.get("floor").getAsInt());
        assertEquals("A2", findData.get("spotName").getAsString());
        assertEquals("ocupada", findData.get("status").getAsString());
        assertEquals(ticketId1, findData.get("ticketId").getAsString());
        assertEquals(entryTime1, findData.get("entryTime").getAsString());

        // findvehicle: Maria tenta localizar ELE0001 (de Carlos) -> 404 Veículo não encontrado
        JsonObject findOther = new JsonObject();
        findOther.addProperty("token", mariaToken);
        findOther.addProperty("licensePlate", "ELE0001");
        JsonObject resFindOther = sendReq("findvehicle", findOther);
        assertEquals(404, resFindOther.get("statusCode").getAsInt());
        assertEquals("Veículo não encontrado. Verifique a placa informada.", resFindOther.get("message").getAsString());

        // findvehicle: Carlos tenta localizar ELE0002 (não estacionado) -> 404 O veículo não está estacionado.
        JsonObject findNotParked = new JsonObject();
        findNotParked.addProperty("token", carlosToken);
        findNotParked.addProperty("licensePlate", "ELE0002");
        JsonObject resFindNotParked = sendReq("findvehicle", findNotParked);
        assertEquals(404, resFindNotParked.get("statusCode").getAsInt());
        assertEquals("O veículo não está estacionado.", resFindNotParked.get("message").getAsString());

        // findvehicle: Admin localiza veículo de qualquer usuário
        JsonObject adminFind = new JsonObject();
        adminFind.addProperty("token", adminToken);
        adminFind.addProperty("licensePlate", "ELE0001");
        assertEquals(200, sendReq("findvehicle", adminFind).get("statusCode").getAsInt());

        // exitvehicle: validações de durationMinutes inválido
        JsonObject badExit0 = new JsonObject();
        badExit0.addProperty("token", mariaToken);
        badExit0.addProperty("licensePlate", "CAR0001");
        badExit0.addProperty("durationMinutes", 0);
        JsonObject resBadExit0 = sendReq("exitvehicle", badExit0);
        assertEquals(400, resBadExit0.get("statusCode").getAsInt());
        assertEquals("Tempo de permanência inválido. Informe um valor em minutos maior que zero.", resBadExit0.get("message").getAsString());

        JsonObject badExitNeg = new JsonObject();
        badExitNeg.addProperty("token", mariaToken);
        badExitNeg.addProperty("licensePlate", "CAR0001");
        badExitNeg.addProperty("durationMinutes", -10);
        assertEquals(400, sendReq("exitvehicle", badExitNeg).get("statusCode").getAsInt());

        JsonObject badExitFloat = new JsonObject();
        badExitFloat.addProperty("token", mariaToken);
        badExitFloat.addProperty("licensePlate", "CAR0001");
        badExitFloat.addProperty("durationMinutes", 15.5);
        assertEquals(400, sendReq("exitvehicle", badExitFloat).get("statusCode").getAsInt());

        // exitvehicle: Carlos tenta dar saída no carro da Maria -> 404
        JsonObject otherExit = new JsonObject();
        otherExit.addProperty("token", carlosToken);
        otherExit.addProperty("licensePlate", "CAR0001");
        otherExit.addProperty("durationMinutes", 30);
        assertEquals(404, sendReq("exitvehicle", otherExit).get("statusCode").getAsInt());

        // exitvehicle: Maria dá saída em CAR0001 com 70 minutos -> R$ 10,00
        JsonObject exitCar1 = new JsonObject();
        exitCar1.addProperty("token", mariaToken);
        exitCar1.addProperty("licensePlate", "CAR0001");
        exitCar1.addProperty("durationMinutes", 70);
        JsonObject resExit1 = sendReq("exitvehicle", exitCar1);
        assertEquals(200, resExit1.get("statusCode").getAsInt());
        assertEquals("Saída registrada com sucesso", resExit1.get("message").getAsString());
        JsonObject exitData = resExit1.getAsJsonObject("data");
        assertEquals(ticketId1, exitData.get("ticketId").getAsString());
        assertEquals("CAR0001", exitData.get("licensePlate").getAsString());
        assertEquals("A2", exitData.get("spotName").getAsString());
        assertEquals(1, exitData.get("floor").getAsInt());
        assertEquals(entryTime1, exitData.get("entryTime").getAsString());
        String expectedExit = LocalDateTime.parse(entryTime1, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                .plusMinutes(70).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        assertEquals(expectedExit, exitData.get("exitTime").getAsString());
        assertEquals(70, exitData.get("durationMinutes").getAsInt());
        assertEquals(0, new BigDecimal("10.00").compareTo(exitData.get("amount").getAsBigDecimal()));

        // Tentativa de saída duplicada -> 404
        JsonObject resDupExit = sendReq("exitvehicle", exitCar1);
        assertEquals(404, resDupExit.get("statusCode").getAsInt());
        assertEquals("O veículo não está estacionado.", resDupExit.get("message").getAsString());

        // Admin dá saída em ELE0001 com 181 min -> R$ 20,00
        JsonObject adminExit = new JsonObject();
        adminExit.addProperty("token", adminToken);
        adminExit.addProperty("licensePlate", "ELE0001");
        adminExit.addProperty("durationMinutes", 181);
        JsonObject resAdminExit = sendReq("exitvehicle", adminExit);
        assertEquals(200, resAdminExit.get("statusCode").getAsInt());
        assertEquals(0, new BigDecimal("20.00").compareTo(resAdminExit.getAsJsonObject("data").get("amount").getAsBigDecimal()));

        // Admin renomeia vaga A2 -> Z9 após saída; ticket arquivado mantém spotName = "A2"
        JsonObject renameA2 = new JsonObject();
        renameA2.addProperty("token", adminToken);
        renameA2.addProperty("spotName", "A2");
        renameA2.addProperty("newSpotName", "Z9");
        assertEquals(200, sendReq("updatevaga", renameA2).get("statusCode").getAsInt());

        Ticket archived = new TicketDAO().getTicketById(ticketId1);
        assertNotNull(archived);
        assertFalse(archived.isActive());
        assertEquals("A2", archived.getSpotName(), "Ticket arquivado não deve ser modificado ao renomear a vaga");
    }

    @Test
    public void testFullParkingAndCombustionUnavailableErrors() throws Exception {
        String adminToken = login("admin", "Admin123!");
        registerUser("Ana Lima", "ana", "Senha123!");
        String anaToken = login("ana", "Senha123!");

        createVaga(adminToken, "E1", 1, "eletrico");
        createVehicle(anaToken, "CMB0001", "Fiat", "Uno", "combustao");
        createVehicle(anaToken, "ELE0001", "BYD", "Mini", "eletrico");
        createVehicle(anaToken, "ELE0002", "GWM", "Ora", "eletrico");

        // Apenas vaga elétrica disponível -> carro combustão recebe 409 específico
        JsonObject enterCmb = new JsonObject();
        enterCmb.addProperty("token", anaToken);
        enterCmb.addProperty("licensePlate", "CMB0001");
        JsonObject resNoCmb = sendReq("entervehicle", enterCmb);
        assertEquals(409, resNoCmb.get("statusCode").getAsInt());
        assertEquals("Não há vagas disponíveis para veículos a combustão.", resNoCmb.get("message").getAsString());

        // Ocupa a única vaga elétrica -> estacionamento totalmente lotado!
        JsonObject enterEle1 = new JsonObject();
        enterEle1.addProperty("token", anaToken);
        enterEle1.addProperty("licensePlate", "ELE0001");
        assertEquals(201, sendReq("entervehicle", enterEle1).get("statusCode").getAsInt());

        JsonObject enterEle2 = new JsonObject();
        enterEle2.addProperty("token", anaToken);
        enterEle2.addProperty("licensePlate", "ELE0002");
        JsonObject resFull = sendReq("entervehicle", enterEle2);
        assertEquals(409, resFull.get("statusCode").getAsInt());
        assertEquals("Estacionamento lotado. Não há vagas disponíveis no momento.", resFull.get("message").getAsString());

        JsonObject availReq = new JsonObject();
        availReq.addProperty("token", anaToken);
        JsonObject availRes = sendReq("getavailability", availReq);
        assertEquals(200, availRes.get("statusCode").getAsInt());
        assertEquals(0, availRes.getAsJsonArray("data").get(0).getAsJsonObject().get("availableSpots").getAsInt());
    }

    // ==================== 4. UPDATEVAGA EP-3 & PROTEÇÕES ====================

    @Test
    public void testUpdateVagaEp3RulesAndParkedProtections() throws Exception {
        String adminToken = login("admin", "Admin123!");
        registerUser("Pedro Alves", "pedro", "Senha123!");
        String pedroToken = login("pedro", "Senha123!");

        createVaga(adminToken, "A1", 1, "combustao");
        createVaga(adminToken, "A2", 1, "combustao");
        createVehicle(pedroToken, "PED1234", "VW", "Polo", "combustao");

        // User tentando updatevaga -> 401 exato
        JsonObject userUpd = new JsonObject();
        userUpd.addProperty("token", pedroToken);
        userUpd.addProperty("spotName", "A1");
        userUpd.addProperty("status", "fora_de_servico");
        JsonObject resUserUpd = sendReq("updatevaga", userUpd);
        assertEquals(401, resUserUpd.get("statusCode").getAsInt());
        assertEquals("Operação permitida somente a administradores", resUserUpd.get("message").getAsString());

        // Nenhum campo informado -> 400
        JsonObject emptyUpd = new JsonObject();
        emptyUpd.addProperty("token", adminToken);
        emptyUpd.addProperty("spotName", "A1");
        JsonObject resEmptyUpd = sendReq("updatevaga", emptyUpd);
        assertEquals(400, resEmptyUpd.get("statusCode").getAsInt());
        assertEquals("Nenhuma alteração informada para a vaga.", resEmptyUpd.get("message").getAsString());

        // Tentar marcar status ocupada manualmente -> 400
        JsonObject manualOcc = new JsonObject();
        manualOcc.addProperty("token", adminToken);
        manualOcc.addProperty("spotName", "A1");
        manualOcc.addProperty("status", "ocupada");
        JsonObject resManualOcc = sendReq("updatevaga", manualOcc);
        assertEquals(400, resManualOcc.get("statusCode").getAsInt());
        assertEquals("Não é possível marcar a vaga como ocupada manualmente. A ocupação é feita pela entrada do veículo.",
                resManualOcc.get("message").getAsString());

        // Tentar vincular licensePlate via updatevaga -> 400
        JsonObject manualPlate = new JsonObject();
        manualPlate.addProperty("token", adminToken);
        manualPlate.addProperty("spotName", "A1");
        manualPlate.addProperty("licensePlate", "PED1234");
        assertEquals(400, sendReq("updatevaga", manualPlate).get("statusCode").getAsInt());

        // Vaga inexistente -> 404
        JsonObject missingSpot = new JsonObject();
        missingSpot.addProperty("token", adminToken);
        missingSpot.addProperty("spotName", "Z9");
        missingSpot.addProperty("floor", 3);
        JsonObject resMissingSpot = sendReq("updatevaga", missingSpot);
        assertEquals(404, resMissingSpot.get("statusCode").getAsInt());
        assertEquals("Vaga não encontrada. Verifique o nome informado.", resMissingSpot.get("message").getAsString());

        // Nome duplicado -> 409
        JsonObject dupSpot = new JsonObject();
        dupSpot.addProperty("token", adminToken);
        dupSpot.addProperty("spotName", "A1");
        dupSpot.addProperty("newSpotName", "A2");
        JsonObject resDupSpot = sendReq("updatevaga", dupSpot);
        assertEquals(409, resDupSpot.get("statusCode").getAsInt());
        assertEquals("Já existe uma vaga com esse nome.", resDupSpot.get("message").getAsString());

        // Transição disponivel -> fora_de_servico -> disponivel
        JsonObject toOut = new JsonObject();
        toOut.addProperty("token", adminToken);
        toOut.addProperty("spotName", "A2");
        toOut.addProperty("status", "fora_de_servico");
        assertEquals(200, sendReq("updatevaga", toOut).get("statusCode").getAsInt());

        JsonObject toAvail = new JsonObject();
        toAvail.addProperty("token", adminToken);
        toAvail.addProperty("spotName", "A2");
        toAvail.addProperty("status", "disponivel");
        assertEquals(200, sendReq("updatevaga", toAvail).get("statusCode").getAsInt());

        // Estaciona PED1234 (entra em A1)
        JsonObject enterPed = new JsonObject();
        enterPed.addProperty("token", pedroToken);
        enterPed.addProperty("licensePlate", "PED1234");
        assertEquals(201, sendReq("entervehicle", enterPed).get("statusCode").getAsInt());

        // Alterar vaga ocupada -> 409 exato
        JsonObject updOccupied = new JsonObject();
        updOccupied.addProperty("token", adminToken);
        updOccupied.addProperty("spotName", "A1");
        updOccupied.addProperty("floor", 2);
        JsonObject resUpdOcc = sendReq("updatevaga", updOccupied);
        assertEquals(409, resUpdOcc.get("statusCode").getAsInt());
        assertEquals("A vaga está ocupada. Registre a saída do veículo antes de alterá-la.", resUpdOcc.get("message").getAsString());

        // Excluir vaga ocupada -> 409
        JsonObject delOccSpot = new JsonObject();
        delOccSpot.addProperty("token", adminToken);
        delOccSpot.addProperty("spotName", "A1");
        assertEquals(409, sendReq("deletevaga", delOccSpot).get("statusCode").getAsInt());

        // Alterar type do veículo estacionado -> 409, mas alterar brand/model -> 200!
        JsonObject updVehType = new JsonObject();
        updVehType.addProperty("token", pedroToken);
        updVehType.addProperty("licensePlate", "PED1234");
        updVehType.addProperty("type", "eletrico");
        assertEquals(409, sendReq("updatevehicle", updVehType).get("statusCode").getAsInt());

        JsonObject updVehBrand = new JsonObject();
        updVehBrand.addProperty("token", pedroToken);
        updVehBrand.addProperty("licensePlate", "PED1234");
        updVehBrand.addProperty("brand", "Volkswagen");
        updVehBrand.add("model", JsonNull.INSTANCE);
        assertEquals(200, sendReq("updatevehicle", updVehBrand).get("statusCode").getAsInt());

        // Excluir veículo estacionado -> 409
        JsonObject delParkedVeh = new JsonObject();
        delParkedVeh.addProperty("token", pedroToken);
        delParkedVeh.addProperty("licensePlate", "PED1234");
        assertEquals(409, sendReq("deletevehicle", delParkedVeh).get("statusCode").getAsInt());

        // Excluir usuário com veículo estacionado -> 409
        JsonObject delParkedUser = new JsonObject();
        delParkedUser.addProperty("token", adminToken);
        delParkedUser.addProperty("username", "pedro");
        assertEquals(409, sendReq("deleteuser", delParkedUser).get("statusCode").getAsInt());

        // Após saída (15 min -> R$ 0,00), excluir usuário remove veículo em cascata e invalida token
        JsonObject exitPed = new JsonObject();
        exitPed.addProperty("token", pedroToken);
        exitPed.addProperty("licensePlate", "PED1234");
        exitPed.addProperty("durationMinutes", 15);
        JsonObject resExitPed = sendReq("exitvehicle", exitPed);
        assertEquals(200, resExitPed.get("statusCode").getAsInt());
        assertEquals(0, new BigDecimal("0.00").compareTo(resExitPed.getAsJsonObject("data").get("amount").getAsBigDecimal()));

        assertEquals(200, sendReq("deleteuser", delParkedUser).get("statusCode").getAsInt());

        // Token do Pedro foi invalidado
        JsonObject checkPedro = new JsonObject();
        checkPedro.addProperty("token", pedroToken);
        assertEquals(401, sendReq("getvehicles", checkPedro).get("statusCode").getAsInt());

        // Veículo do Pedro foi removido em cascata
        JsonObject checkAllVeh = new JsonObject();
        checkAllVeh.addProperty("token", adminToken);
        assertEquals(0, sendReq("readvehicles", checkAllVeh).getAsJsonArray("data").size());
    }

    // ==================== 5. PERSISTÊNCIA APÓS REINÍCIO & ATOMICIDADE EM FALHA ====================

    @Test
    public void testPersistenceAcrossRestartAndRollbackOnFailure() throws Exception {
        String adminToken = login("admin", "Admin123!");
        registerUser("Lucas Melo", "lucas", "Senha123!");
        String lucasToken = login("lucas", "Senha123!");

        createVaga(adminToken, "A1", 1, "combustao");
        createVehicle(lucasToken, "LUC1234", "Fiat", "Argo", "combustao");

        // Falha de persistência ao gravar ticket -> 500 e rollback da vaga!
        InMemoryGarageJdbcDriver.setFailOnTicketInsert(true);
        JsonObject enterReq = new JsonObject();
        enterReq.addProperty("token", lucasToken);
        enterReq.addProperty("licensePlate", "LUC1234");
        JsonObject resFailEnter = sendReq("entervehicle", enterReq);
        assertEquals(500, resFailEnter.get("statusCode").getAsInt());
        assertEquals("Erro interno do servidor. Tente novamente mais tarde.", resFailEnter.get("message").getAsString());
        InMemoryGarageJdbcDriver.setFailOnTicketInsert(false);

        // Vaga A1 continua disponível (rollback funcionou)
        JsonObject reqAvail = new JsonObject();
        reqAvail.addProperty("token", lucasToken);
        assertEquals(1, sendReq("getavailability", reqAvail).getAsJsonArray("data").get(0).getAsJsonObject().get("availableSpots").getAsInt());

        // Agora entra normalmente
        JsonObject resEnter = sendReq("entervehicle", enterReq);
        assertEquals(201, resEnter.get("statusCode").getAsInt());
        String ticketId = resEnter.getAsJsonObject("data").get("ticketId").getAsString();

        // Falha ao encerrar ticket na saída -> 500 e rollback da liberação da vaga!
        InMemoryGarageJdbcDriver.setFailOnTicketClose(true);
        JsonObject exitReq = new JsonObject();
        exitReq.addProperty("token", lucasToken);
        exitReq.addProperty("licensePlate", "LUC1234");
        exitReq.addProperty("durationMinutes", 60);
        assertEquals(500, sendReq("exitvehicle", exitReq).get("statusCode").getAsInt());
        InMemoryGarageJdbcDriver.setFailOnTicketClose(false);

        // Simula reinício do servidor (limpa cache de memória e reinicia contexto)
        stopServerContext();
        clearSessionMemory();
        startServerContext();

        JsonObject findReq = new JsonObject();
        findReq.addProperty("token", lucasToken);
        findReq.addProperty("licensePlate", "LUC1234");
        JsonObject resFindAfterRestart = sendReq("findvehicle", findReq);
        assertEquals(200, resFindAfterRestart.get("statusCode").getAsInt());
        assertEquals(ticketId, resFindAfterRestart.getAsJsonObject("data").get("ticketId").getAsString());

        // Falha total de conexão com banco -> 500 e servidor continua funcional após recuperação
        InMemoryGarageJdbcDriver.setFailAllConnections(true);
        JsonObject resDbDown = sendReq("getavailability", reqAvail);
        assertEquals(500, resDbDown.get("statusCode").getAsInt());
        assertEquals("Erro interno do servidor. Tente novamente mais tarde.", resDbDown.get("message").getAsString());
        InMemoryGarageJdbcDriver.setFailAllConnections(false);

        // Saída funciona normalmente após recuperação do banco (60 min -> R$ 5,00)
        JsonObject resExitOk = sendReq("exitvehicle", exitReq);
        assertEquals(200, resExitOk.get("statusCode").getAsInt());
        assertEquals(0, new BigDecimal("5.00").compareTo(resExitOk.getAsJsonObject("data").get("amount").getAsBigDecimal()));
    }

    // ==================== 6. CONCORRÊNCIA ====================

    @Test
    public void testConcurrentEntriesExitsAndDuplicatePlateCreation() throws Exception {
        String adminToken = login("admin", "Admin123!");
        registerUser("User Um", "user1", "Senha123!");
        registerUser("User Dois", "user2", "Senha123!");
        String token1 = login("user1", "Senha123!");
        String token2 = login("user2", "Senha123!");

        createVaga(adminToken, "A1", 1, "combustao");
        createVehicle(token1, "CON0001", "Ford", "Ka", "combustao");
        createVehicle(token2, "CON0002", "Fiat", "Mobi", "combustao");

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Integer>> entryTasks = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                entryTasks.add(() -> {
                    JsonObject d = new JsonObject();
                    d.addProperty("token", token1);
                    d.addProperty("licensePlate", "CON0001");
                    return sendReq("entervehicle", d).get("statusCode").getAsInt();
                });
                entryTasks.add(() -> {
                    JsonObject d = new JsonObject();
                    d.addProperty("token", token2);
                    d.addProperty("licensePlate", "CON0002");
                    return sendReq("entervehicle", d).get("statusCode").getAsInt();
                });
            }

            List<Future<Integer>> entryResults = pool.invokeAll(entryTasks);
            long createdCount = entryResults.stream().map(this::getUnchecked).filter(c -> c == 201).count();
            long conflictCount = entryResults.stream().map(this::getUnchecked).filter(c -> c == 409).count();
            assertEquals(1, createdCount, "Exatamente 1 veículo deve ocupar a única vaga disponível");
            assertEquals(7, conflictCount, "As outras 7 requisições concorrentes devem receber 409");

            String parkedPlate = sendReq("findvehicle", buildPlateData(adminToken, "CON0001")).get("statusCode").getAsInt() == 200
                    ? "CON0001" : "CON0002";

            List<Callable<Integer>> exitTasks = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                exitTasks.add(() -> {
                    JsonObject d = new JsonObject();
                    d.addProperty("token", adminToken);
                    d.addProperty("licensePlate", parkedPlate);
                    d.addProperty("durationMinutes", 16);
                    return sendReq("exitvehicle", d).get("statusCode").getAsInt();
                });
            }
            List<Future<Integer>> exitResults = pool.invokeAll(exitTasks);
            long exitOkCount = exitResults.stream().map(this::getUnchecked).filter(c -> c == 200).count();
            long exitNotFoundCount = exitResults.stream().map(this::getUnchecked).filter(c -> c == 404).count();
            assertEquals(1, exitOkCount, "Exatamente 1 saída deve ter sucesso");
            assertEquals(5, exitNotFoundCount, "As outras 5 saídas concorrentes devem receber 404");

            List<Callable<Integer>> plateTasks = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                String tok = (i % 2 == 0) ? token1 : token2;
                plateTasks.add(() -> {
                    JsonObject d = new JsonObject();
                    d.addProperty("token", tok);
                    d.addProperty("licensePlate", "RAC9999");
                    d.addProperty("brand", "Honda");
                    d.addProperty("model", "Fit");
                    d.addProperty("type", "combustao");
                    return sendReq("createvehicle", d).get("statusCode").getAsInt();
                });
            }
            List<Future<Integer>> plateResults = pool.invokeAll(plateTasks);
            long plateOk = plateResults.stream().map(this::getUnchecked).filter(c -> c == 201).count();
            long plateDup = plateResults.stream().map(this::getUnchecked).filter(c -> c == 409).count();
            assertEquals(1, plateOk, "Exatamente 1 cadastro de placa simultâneo deve ter sucesso");
            assertEquals(5, plateDup, "Os demais cadastros concorrentes devem receber 409");
        } finally {
            pool.shutdownNow();
        }
    }

    // ==================== 7. REGRESSÃO EP-1 E EP-2 ====================

    @Test
    public void testEp1AndEp2Regression() throws Exception {
        String adminToken = login("admin", "Admin123!");

        JsonObject regAdmin2 = new JsonObject();
        regAdmin2.addProperty("name", "Segundo Admin");
        regAdmin2.addProperty("username", "admin2");
        regAdmin2.addProperty("password", "Admin123!");
        regAdmin2.addProperty("role", "admin");
        regAdmin2.addProperty("token", adminToken);
        assertEquals(201, sendReq("register", regAdmin2).get("statusCode").getAsInt());

        registerUser("Usuario Comum", "comum", "Senha123!");
        String userToken = login("comum", "Senha123!");

        JsonObject regIncomplete1 = new JsonObject();
        regIncomplete1.addProperty("name", "Teste Um");
        regIncomplete1.addProperty("username", "teste1");
        regIncomplete1.addProperty("password", "Senha123!");
        regIncomplete1.addProperty("role", "admin");
        assertEquals(400, sendReq("register", regIncomplete1).get("statusCode").getAsInt());

        JsonObject regUserAsAdmin = new JsonObject();
        regUserAsAdmin.addProperty("name", "Teste Dois");
        regUserAsAdmin.addProperty("username", "teste2");
        regUserAsAdmin.addProperty("password", "Senha123!");
        regUserAsAdmin.addProperty("role", "admin");
        regUserAsAdmin.addProperty("token", userToken);
        JsonObject resRegDeny = sendReq("register", regUserAsAdmin);
        assertEquals(401, resRegDeny.get("statusCode").getAsInt());
        assertEquals("Operação não autorizada. Apenas administradores podem cadastrar administradores.",
                resRegDeny.get("message").getAsString());

        JsonObject getSelf = new JsonObject();
        getSelf.addProperty("token", userToken);
        getSelf.addProperty("username", "comum");
        JsonObject resSelf = sendReq("getuser", getSelf);
        assertEquals(200, resSelf.get("statusCode").getAsInt());
        assertEquals("user", resSelf.getAsJsonObject("data").get("role").getAsString());

        JsonObject getOther = new JsonObject();
        getOther.addProperty("token", userToken);
        getOther.addProperty("username", "admin");
        assertEquals(401, sendReq("getuser", getOther).get("statusCode").getAsInt());

        JsonObject adminGetOther = new JsonObject();
        adminGetOther.addProperty("token", adminToken);
        adminGetOther.addProperty("username", "comum");
        assertEquals(200, sendReq("getuser", adminGetOther).get("statusCode").getAsInt());

        JsonObject updName = new JsonObject();
        updName.addProperty("token", userToken);
        updName.addProperty("username", "comum");
        updName.addProperty("name", "Usuario Atualizado");
        assertEquals(200, sendReq("updateusername", updName).get("statusCode").getAsInt());

        JsonObject updPass = new JsonObject();
        updPass.addProperty("token", userToken);
        updPass.addProperty("username", "comum");
        updPass.addProperty("oldPassword", "Senha123!");
        updPass.addProperty("newPassword", "NovaSenha1!");
        assertEquals(200, sendReq("updateuserpassword", updPass).get("statusCode").getAsInt());

        JsonObject oldLogin = new JsonObject();
        oldLogin.addProperty("username", "comum");
        oldLogin.addProperty("password", "Senha123!");
        assertEquals(401, sendReq("login", oldLogin).get("statusCode").getAsInt());
        String newToken = login("comum", "NovaSenha1!");

        createVaga(adminToken, "V1", 1, "combustao");
        JsonObject getVagasReq = new JsonObject();
        getVagasReq.addProperty("token", newToken);
        JsonObject getVagasRes = sendReq("getvagas", getVagasReq);
        assertEquals(200, getVagasRes.get("statusCode").getAsInt());
        assertEquals(1, getVagasRes.getAsJsonArray("data").size());

        JsonObject delVagaReq = new JsonObject();
        delVagaReq.addProperty("token", adminToken);
        delVagaReq.addProperty("spotName", "V1");
        assertEquals(200, sendReq("deletevaga", delVagaReq).get("statusCode").getAsInt());

        JsonObject logoutReq = new JsonObject();
        logoutReq.addProperty("token", newToken);
        assertEquals(200, sendReq("logout", logoutReq).get("statusCode").getAsInt());
        assertEquals(401, sendReq("getvagas", getVagasReq).get("statusCode").getAsInt());

        JsonObject stillValidReq = new JsonObject();
        stillValidReq.addProperty("token", userToken);
        assertEquals(200, sendReq("getvagas", stillValidReq).get("statusCode").getAsInt());
    }

    private JsonObject buildPlateData(String token, String plate) {
        JsonObject d = new JsonObject();
        d.addProperty("token", token);
        d.addProperty("licensePlate", plate);
        return d;
    }

    private Integer getUnchecked(Future<Integer> future) {
        try {
            return future.get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static class LocalStreamSocket extends Socket {
        private final ByteArrayInputStream in;
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private volatile boolean closed = false;

        LocalStreamSocket(String inputLine) {
            this.in = new ByteArrayInputStream(inputLine.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public InputStream getInputStream() {
            return in;
        }

        @Override
        public OutputStream getOutputStream() {
            return out;
        }

        @Override
        public InetAddress getInetAddress() {
            return InetAddress.getLoopbackAddress();
        }

        @Override
        public synchronized void close() throws IOException {
            closed = true;
        }

        @Override
        public boolean isClosed() {
            return closed;
        }

        String getOutputText() {
            return out.toString(StandardCharsets.UTF_8);
        }
    }
}
