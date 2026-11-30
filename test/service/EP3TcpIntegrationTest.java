package service;

import static org.junit.jupiter.api.Assertions.*;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Assumptions;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Executa exatamente toda a suíte EP3ServerIntegrationTest utilizando conexões TCP reais
 * (ServerSocket + 1 Socket TCP por requisição) quando o ambiente permite loopback TCP.
 */
public class EP3TcpIntegrationTest extends EP3ServerIntegrationTest {

    private ServerService serverService;
    private int serverPort;

    @Override
    protected void startServerContext() throws Exception {
        serverService = new ServerService(0, null);
        serverService.iniciarServidor();
        long deadline = System.currentTimeMillis() + 5000;
        while (!serverService.isRodando() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(serverService.isRodando(), "Servidor TCP deveria iniciar corretamente");
        serverPort = serverService.getLocalPort();

        // Verifica se o ambiente permite conexão TCP loopback (ex.: fora de sandbox restrito)
        try (Socket probe = new Socket("127.0.0.1", serverPort)) {
            probe.setSoTimeout(2000);
        } catch (Exception e) {
            stopServerContext();
            Assumptions.assumeTrue(false, "Conexões TCP loopback bloqueadas neste ambiente: " + e.getMessage());
        }
    }

    @Override
    protected void stopServerContext() {
        if (serverService != null) {
            serverService.fecharServidor();
            serverService = null;
        }
    }

    @Override
    protected JsonObject sendRaw(String rawLine) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", serverPort);
             PrintWriter out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            socket.setSoTimeout(5000);
            out.println(rawLine);
            String respLine = in.readLine();
            assertNotNull(respLine, "Servidor deve retornar resposta JSON antes de fechar a conexão");
            assertNull(in.readLine(), "Servidor deve encerrar a conexão TCP após enviar a resposta");
            return JsonParser.parseString(respLine).getAsJsonObject();
        }
    }
}
