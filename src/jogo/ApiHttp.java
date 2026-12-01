package jogo;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.BindException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

public class ApiHttp {

    private static final int PORTA_HTTP_PADRAO = 8080;
    private static final int MAX_TENTATIVAS_PORTA = 10;
    private static final String HOST_RMI_PADRAO = "localhost";
    private static final int PORTA_RMI_PADRAO = Registry.REGISTRY_PORT;

    private static final Map<String, String> ARQUIVOS_ESTATICOS = Map.of(
            "/", "index.html",
            "/index.html", "index.html",
            "/style.css", "style.css",
            "/script.js", "script.js"
    );

    private static final Map<String, String> TIPOS_CONTEUDO = Map.of(
            "html", "text/html; charset=UTF-8",
            "css", "text/css; charset=UTF-8",
            "js", "application/javascript; charset=UTF-8"
    );

    private static String hostRmi = HOST_RMI_PADRAO;
    private static int portaRmi = PORTA_RMI_PADRAO;
    private static Path diretorioFrontend;
    private static volatile JogoRemoto jogo;

    @FunctionalInterface
    private interface RotaHandler {
        String executar(Map<String, String> dados) throws Exception;
    }

    @FunctionalInterface
    private interface ChamadaRemota<T> {
        T executar(JogoRemoto stub) throws RemoteException;
    }

    public static void main(String[] args) throws Exception {
        int portaHttp = PORTA_HTTP_PADRAO;
        boolean portaHttpExplicita = false;

        String propPortaHttp = System.getProperty("porta.http");
        if (propPortaHttp != null && !propPortaHttp.isBlank()) {
            portaHttp = parsePorta(propPortaHttp, "HTTP");
            portaHttpExplicita = true;
        }

        String propHostRmi = System.getProperty("host.rmi");
        if (propHostRmi != null && !propHostRmi.isBlank()) {
            hostRmi = propHostRmi.trim();
        }

        String propPortaRmi = System.getProperty("porta.rmi");
        if (propPortaRmi != null && !propPortaRmi.isBlank()) {
            portaRmi = parsePorta(propPortaRmi, "RMI");
        }

        if (args.length > 0 && !args[0].isBlank()) {
            String primeiro = args[0].trim();
            if (ehNumeroInteiro(primeiro)) {
                portaHttp = parsePorta(primeiro, "HTTP");
                portaHttpExplicita = true;
                if (args.length > 1 && !args[1].isBlank()) {
                    hostRmi = args[1].trim();
                }
                if (args.length > 2 && !args[2].isBlank()) {
                    portaRmi = parsePorta(args[2], "RMI");
                }
            } else {
                hostRmi = primeiro;
                if (args.length > 1 && !args[1].isBlank()) {
                    portaRmi = parsePorta(args[1], "RMI");
                }
                if (args.length > 2 && !args[2].isBlank()) {
                    portaHttp = parsePorta(args[2], "HTTP");
                    portaHttpExplicita = true;
                }
            }
        }

        diretorioFrontend = localizarDiretorioFrontend();
        if (diretorioFrontend == null) {
            System.err.println("Aviso: diretório 'frontend' não encontrado. Apenas as rotas da API estarão disponíveis.");
        }

        try {
            conectarRmi();
        } catch (Exception e) {
            System.err.println("Aviso: servidor RMI (" + hostRmi + ":" + portaRmi
                    + ") ainda não disponível na inicialização. Tentará reconectar sob demanda.");
        }

        HttpServer servidor = criarServidorHttp(portaHttp, portaHttpExplicita);
        int portaAtiva = servidor.getAddress().getPort();

        servidor.createContext("/", ApiHttp::tratarArquivoEstatico);
        servidor.createContext("/health", exchange -> tratarRota(exchange, dados -> "{\"ok\":true}"));
        servidor.createContext("/entrar", exchange -> tratarRota(exchange, ApiHttp::entrar));
        servidor.createContext("/jogar", exchange -> tratarRota(exchange, ApiHttp::jogar));
        servidor.createContext("/consultar", exchange -> tratarRota(exchange, ApiHttp::consultar));
        servidor.createContext("/nova-rodada", exchange -> tratarRota(exchange, ApiHttp::novaRodada));
        servidor.createContext("/sair", exchange -> tratarRota(exchange, ApiHttp::sair));

        servidor.setExecutor(Executors.newCachedThreadPool());
        servidor.start();

        System.out.println("API HTTP iniciada na porta " + portaAtiva + " (RMI: " + hostRmi + ":" + portaRmi + ").");
        System.out.println("Acesse localmente: http://localhost:" + portaAtiva);
        for (String ip : listarIpsLocais()) {
            System.out.println("Acesse na rede:    http://" + ip + ":" + portaAtiva);
        }
    }

    private static HttpServer criarServidorHttp(int portaInicial, boolean portaExplicita) throws IOException {
        if (portaExplicita) {
            try {
                return HttpServer.create(new InetSocketAddress(portaInicial), 0);
            } catch (BindException e) {
                throw new BindException("A porta HTTP " + portaInicial + " já está em uso. Escolha outra porta.");
            }
        }

        BindException ultimoErro = null;
        for (int tentativa = 0; tentativa <= MAX_TENTATIVAS_PORTA; tentativa++) {
            int porta = portaInicial + tentativa;
            try {
                HttpServer servidor = HttpServer.create(new InetSocketAddress(porta), 0);
                if (tentativa > 0) {
                    System.err.println("Aviso: porta " + portaInicial + " já estava em uso. Usando porta " + porta + ".");
                }
                return servidor;
            } catch (BindException e) {
                ultimoErro = e;
            }
        }

        throw new BindException("Não foi possível iniciar a API HTTP entre as portas "
                + portaInicial + " e " + (portaInicial + MAX_TENTATIVAS_PORTA) + ": "
                + (ultimoErro != null ? ultimoErro.getMessage() : "portas ocupadas"));
    }

    private static boolean ehNumeroInteiro(String texto) {
        for (int i = 0; i < texto.length(); i++) {
            if (!Character.isDigit(texto.charAt(i))) {
                return false;
            }
        }
        return !texto.isEmpty();
    }

    private static int parsePorta(String texto, String nome) {
        try {
            int porta = Integer.parseInt(texto.trim());
            if (porta < 1 || porta > 65535) {
                throw new IllegalArgumentException("Porta " + nome + " fora do intervalo (1-65535): " + texto);
            }
            return porta;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Porta " + nome + " inválida: " + texto, e);
        }
    }

    private static Path localizarDiretorioFrontend() {
        List<Path> candidatos = new ArrayList<>();
        candidatos.add(Path.of("frontend"));
        candidatos.add(Path.of("..", "frontend"));

        try {
            var codeSource = ApiHttp.class.getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation() != null) {
                Path base = Path.of(codeSource.getLocation().toURI());
                Path pasta = Files.isDirectory(base) ? base : base.getParent();
                if (pasta != null) {
                    candidatos.add(pasta.resolve("frontend"));
                    if (pasta.getParent() != null) {
                        candidatos.add(pasta.getParent().resolve("frontend"));
                    }
                }
            }
        } catch (Exception ignored) {
        }

        for (Path candidato : candidatos) {
            Path normalizado = candidato.toAbsolutePath().normalize();
            if (Files.isDirectory(normalizado) && Files.isRegularFile(normalizado.resolve("index.html"))) {
                return normalizado;
            }
        }
        return null;
    }

    private static List<String> listarIpsLocais() {
        List<String> ips = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface iface = interfaces.nextElement();
                if (!iface.isUp() || iface.isLoopback() || iface.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> enderecos = iface.getInetAddresses();
                while (enderecos.hasMoreElements()) {
                    InetAddress addr = enderecos.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        ips.add(addr.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return ips;
    }

    private static void tratarArquivoEstatico(HttpExchange exchange) throws IOException {
        String metodo = exchange.getRequestMethod();
        if (!"GET".equalsIgnoreCase(metodo) && !"HEAD".equalsIgnoreCase(metodo)) {
            aplicarHeadersCors(exchange);
            responderJson(exchange, 405, "{\"erro\":\"Método não permitido.\"}");
            return;
        }

        String caminho = exchange.getRequestURI().getPath();
        if ("/favicon.ico".equals(caminho)) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }

        String nomeArquivo = ARQUIVOS_ESTATICOS.get(caminho);
        if (nomeArquivo == null || diretorioFrontend == null) {
            aplicarHeadersCors(exchange);
            String msg = diretorioFrontend == null
                    ? "Diretório frontend não encontrado no servidor."
                    : "Rota não encontrada.";
            responderJson(exchange, 404, formatarErro(msg));
            return;
        }

        Path arquivo = diretorioFrontend.resolve(nomeArquivo).normalize();
        if (!arquivo.startsWith(diretorioFrontend) || !Files.isRegularFile(arquivo)) {
            aplicarHeadersCors(exchange);
            responderJson(exchange, 404, formatarErro("Arquivo não encontrado."));
            return;
        }

        String extensao = nomeArquivo.substring(nomeArquivo.lastIndexOf('.') + 1);
        String contentType = TIPOS_CONTEUDO.getOrDefault(extensao, "application/octet-stream");
        byte[] conteudo = Files.readAllBytes(arquivo);

        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");

        if ("HEAD".equalsIgnoreCase(metodo)) {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
            return;
        }

        exchange.sendResponseHeaders(200, conteudo.length);
        try (OutputStream saida = exchange.getResponseBody()) {
            saida.write(conteudo);
        }
    }

    private static synchronized JogoRemoto conectarRmi() throws RemoteException, NotBoundException {
        Registry registro = LocateRegistry.getRegistry(hostRmi, portaRmi);
        jogo = (JogoRemoto) registro.lookup(JogoRemoto.NOME);
        return jogo;
    }

    private static <T> T chamarRmi(ChamadaRemota<T> acao) throws Exception {
        JogoRemoto stub = jogo;
        if (stub == null) {
            stub = conectarRmi();
        }

        try {
            return acao.executar(stub);
        } catch (RemoteException e) {
            stub = conectarRmi();
            return acao.executar(stub);
        }
    }

    private static void tratarRota(HttpExchange exchange, RotaHandler handler) throws IOException {
        aplicarHeadersCors(exchange);

        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }

        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            responderJson(exchange, 405, "{\"erro\":\"Método não permitido. Use GET.\"}");
            return;
        }

        int statusCode = 200;
        String jsonResposta;

        try {
            Map<String, String> dados = parametros(exchange);
            jsonResposta = handler.executar(dados);
        } catch (IllegalArgumentException e) {
            statusCode = 400;
            jsonResposta = formatarErro(e.getMessage());
        } catch (IllegalStateException e) {
            statusCode = 409;
            jsonResposta = formatarErro(e.getMessage());
        } catch (RemoteException | NotBoundException e) {
            statusCode = 502;
            jsonResposta = formatarErro("Falha na comunicação com o servidor do jogo: " + e.getMessage());
        } catch (Exception e) {
            statusCode = 500;
            jsonResposta = formatarErro(e.getMessage());
        }

        try {
            responderJson(exchange, statusCode, jsonResposta);
        } catch (IOException e) {
            exchange.close();
        }
    }

    private static void aplicarHeadersCors(HttpExchange exchange) {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json; charset=UTF-8");
        headers.set("Access-Control-Allow-Origin", "*");
        headers.set("Access-Control-Allow-Methods", "GET, OPTIONS");
        headers.set("Access-Control-Allow-Headers", "Content-Type");
        headers.set("Access-Control-Allow-Private-Network", "true");
    }

    private static void responderJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        if (exchange.getResponseHeaders().getFirst("Content-Type") == null) {
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        }
        byte[] resposta = json.getBytes(StandardCharsets.UTF_8);
        if (resposta.length == 0) {
            exchange.sendResponseHeaders(statusCode, -1);
            exchange.close();
            return;
        }
        exchange.sendResponseHeaders(statusCode, resposta.length);

        try (OutputStream saida = exchange.getResponseBody()) {
            saida.write(resposta);
        }
    }

    private static Map<String, String> parametros(HttpExchange exchange) {
        Map<String, String> mapa = new HashMap<>();
        String consulta = exchange.getRequestURI().getRawQuery();

        if (consulta != null && !consulta.isBlank()) {
            for (String parte : consulta.split("&")) {
                String[] item = parte.split("=", 2);
                if (item.length == 2) {
                    mapa.put(
                            URLDecoder.decode(item[0], StandardCharsets.UTF_8),
                            URLDecoder.decode(item[1], StandardCharsets.UTF_8)
                    );
                }
            }
        }

        return mapa;
    }

    private static int obterId(Map<String, String> dados) {
        String idTexto = dados.get("id");
        if (idTexto == null || idTexto.isBlank()) {
            throw new IllegalArgumentException("O parâmetro 'id' é obrigatório.");
        }

        try {
            return Integer.parseInt(idTexto);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("O parâmetro 'id' deve ser um número inteiro válido.");
        }
    }

    private static String formatarErro(String mensagem) {
        if (mensagem == null || mensagem.isBlank()) {
            mensagem = "Erro interno no servidor.";
        }

        StringBuilder escapada = new StringBuilder(mensagem.length() + 16);
        for (int i = 0; i < mensagem.length(); i++) {
            char c = mensagem.charAt(i);
            switch (c) {
                case '\\' -> escapada.append("\\\\");
                case '"' -> escapada.append("\\\"");
                case '\r' -> {}
                case '\n', '\t' -> escapada.append(' ');
                case '\b' -> escapada.append("\\b");
                case '\f' -> escapada.append("\\f");
                default -> {
                    if (c < 0x20) {
                        escapada.append(String.format("\\u%04x", (int) c));
                    } else {
                        escapada.append(c);
                    }
                }
            }
        }

        return "{\"erro\":\"" + escapada + "\"}";
    }

    private static String entrar(Map<String, String> dados) throws Exception {
        int id = chamarRmi(JogoRemoto::entrar);
        return "{\"id\":" + id + "}";
    }

    private static String jogar(Map<String, String> dados) throws Exception {
        int id = obterId(dados);
        String jogadaTexto = dados.get("jogada");

        if (jogadaTexto == null || jogadaTexto.isBlank()) {
            throw new IllegalArgumentException("O parâmetro 'jogada' é obrigatório.");
        }

        Jogada jogada;
        try {
            jogada = Jogada.valueOf(jogadaTexto.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Jogada inválida: " + jogadaTexto);
        }

        chamarRmi(stub -> {
            stub.jogar(id, jogada);
            return null;
        });

        return "{\"sucesso\":true}";
    }

    private static String consultar(Map<String, String> dados) throws Exception {
        int id = obterId(dados);
        EstadoRodada estado = chamarRmi(stub -> stub.consultar(id));

        String resultado = estado.resultado == null
                ? "null"
                : "\"" + estado.resultado.name() + "\"";

        String jogadaAdversario = estado.jogadaAdversario == null
                ? "null"
                : "\"" + estado.jogadaAdversario.name() + "\"";

        return "{"
                + "\"adversarioConectado\":" + estado.adversarioConectado + ","
                + "\"euJoguei\":" + estado.euJoguei + ","
                + "\"rodadaFinalizada\":" + estado.rodadaFinalizada + ","
                + "\"resultado\":" + resultado + ","
                + "\"jogadaAdversario\":" + jogadaAdversario + ","
                + "\"vitorias\":" + estado.vitorias + ","
                + "\"derrotas\":" + estado.derrotas + ","
                + "\"empates\":" + estado.empates
                + "}";
    }

    private static String novaRodada(Map<String, String> dados) throws Exception {
        int id = obterId(dados);
        chamarRmi(stub -> {
            stub.novaRodada(id);
            return null;
        });

        return "{\"sucesso\":true}";
    }

    private static String sair(Map<String, String> dados) throws Exception {
        int id = obterId(dados);
        chamarRmi(stub -> {
            stub.sair(id);
            return null;
        });

        return "{\"sucesso\":true}";
    }
}