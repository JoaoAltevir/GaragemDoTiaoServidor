package service;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

import dao.BancoDados;
import gui.HomeWindow;

public class ServerService {

    private final int porta;
    private volatile boolean rodando;
    private ServerSocket serverSocket;
    private final HomeWindow homeServer;

    public ServerService(int porta, HomeWindow home) {
        this.porta = porta;
        this.homeServer = home;
    }

    public void iniciarServidor() {
        if (rodando) {
            return;
        }

        this.rodando = true;
        try {
            BancoDados.inicializarSchema();
        } catch (Exception e) {
            log("[ERRO] Falha ao inicializar schema do banco de dados: " + e.getMessage());
        }

        new UserService().ensureDefaultAdmin();

        new Thread(() -> {
            try {
                this.serverSocket = new ServerSocket(porta);
                log("[SERVIDOR] Servidor iniciado na porta " + porta);

                while (rodando) {
                    Socket socketClient = serverSocket.accept();
                    String ip = socketClient.getInetAddress() != null
                            ? socketClient.getInetAddress().getHostAddress()
                            : "desconhecido";
                    log("[SERVIDOR] Cliente conectado: /" + ip);

                    ClientService clientThread = new ClientService(socketClient, this.homeServer);
                    clientThread.start();
                }
            } catch (IOException e) {
                if (rodando) {
                    log("[ERRO] Erro no servidor: " + e.getMessage());
                } else {
                    log("[SERVIDOR] Servidor encerrado");
                }
            }
        }, "Server-Accept-Thread").start();
    }

    public void fecharServidor() {
        this.rodando = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException e) {
            log("[ERRO] Erro ao fechar ServerSocket: " + e.getMessage());
        }
    }

    public int getLocalPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : porta;
    }

    public boolean isRodando() {
        return rodando && serverSocket != null && !serverSocket.isClosed();
    }

    private void log(String message) {
        System.out.println(message);
        if (homeServer != null) {
            homeServer.appendLog(message);
        }
    }
}
