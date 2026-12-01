const mensagem = document.getElementById("mensagem");
const botoes = document.querySelectorAll(".opcao");
const botaoNovaRodada = document.getElementById("novaRodada");
const conexaoBox = document.getElementById("conexaoBox");
const apiInput = document.getElementById("apiInput");
const botaoConectarApi = document.getElementById("conectarApi");

let apiBase = null;
let idJogador = null;
let consultando = false;
let intervaloConsulta = null;
let pediuNova = false;
let saiu = false;

function normalizarUrlApi(valor) {
    let url = (valor || "").trim();
    if (!url) return "";
    if (!/^https?:\/\//i.test(url)) {
        url = `http://${url}`;
    }
    return url.replace(/\/+$/, "");
}

async function resolverApiBase() {
    const params = new URLSearchParams(window.location.search);
    const paramApi = params.get("api");
    if (paramApi) {
        return normalizarUrlApi(paramApi);
    }

    const paramHost = params.get("host");
    if (paramHost) {
        const porta = params.get("porta") || "8080";
        return normalizarUrlApi(`${paramHost}:${porta}`);
    }

    if (window.location.protocol === "http:" || window.location.protocol === "https:") {
        const origem = window.location.origin;
        try {
            const controller = new AbortController();
            const timer = setTimeout(() => controller.abort(), 1500);
            const resp = await fetch(`${origem}/health`, { signal: controller.signal });
            clearTimeout(timer);
            if (resp.ok) {
                const dados = await resp.json();
                if (dados && dados.ok) {
                    return origem;
                }
            }
        } catch {
            // Origem atual não é a API (ex.: Live Server); tenta porta padrão 8080 no mesmo host.
        }
        const host = window.location.hostname || "localhost";
        return `http://${host}:8080`;
    }

    return "http://localhost:8080";
}

function mostrarPainelConexao(mostrar) {
    if (!conexaoBox) return;
    conexaoBox.hidden = !mostrar;
    if (mostrar && apiInput && apiBase) {
        apiInput.value = apiBase;
    }
}

async function requisicao(endpoint) {
    const resposta = await fetch(`${apiBase}${endpoint}`);
    const texto = await resposta.text();
    let dados = null;

    if (texto) {
        try {
            dados = JSON.parse(texto);
        } catch {
            dados = null;
        }
    }

    if (!resposta.ok || (dados && dados.erro)) {
        throw new Error((dados && dados.erro) || `Erro HTTP ${resposta.status} ao comunicar com o servidor.`);
    }

    if (!dados) {
        const previa = texto ? texto.slice(0, 120) : "(resposta vazia)";
        throw new Error(`Resposta JSON inválida do servidor (${resposta.status}): ${previa}`);
    }

    return dados;
}

async function entrar() {
    if (!apiBase) {
        apiBase = await resolverApiBase();
    }

    if (intervaloConsulta !== null) {
        clearInterval(intervaloConsulta);
        intervaloConsulta = null;
    }

    saiu = false;
    pediuNova = false;
    botoes.forEach(botao => botao.disabled = true);
    botaoNovaRodada.disabled = true;

    try {
        const dados = await requisicao("/entrar");

        idJogador = dados.id;
        mostrarPainelConexao(false);

        mensagem.textContent =
            `Você entrou como Jogador ${idJogador}. Aguardando adversário...`;

        await consultarEstado();

        intervaloConsulta = setInterval(consultarEstado, 1000);

    } catch (erro) {
        idJogador = null;
        const detalhe = erro.message === "Failed to fetch"
            ? `Não foi possível acessar a API em ${apiBase}. Verifique se a ApiHttp está rodando.`
            : erro.message;
        mensagem.textContent = detalhe;
        mostrarPainelConexao(true);
    }
}

async function jogar(jogada) {
    if (idJogador === null) return;

    try {
        await requisicao(
            `/jogar?id=${idJogador}&jogada=${jogada}`
        );

        botoes.forEach(botao => botao.disabled = true);

        mensagem.textContent =
            "Jogada enviada! Aguardando o adversário...";

        consultarEstado();

    } catch (erro) {
        mensagem.textContent = erro.message;
    }
}

async function consultarEstado() {
    if (idJogador === null || consultando) return;

    consultando = true;

    try {
        const estado = await requisicao(
            `/consultar?id=${idJogador}`
        );

        document.getElementById("vitorias").textContent =
            estado.vitorias;

        document.getElementById("derrotas").textContent =
            estado.derrotas;

        document.getElementById("empates").textContent =
            estado.empates;

        if (!estado.adversarioConectado) {
            pediuNova = false;
            botoes.forEach(botao => botao.disabled = true);
            botaoNovaRodada.disabled = true;
            mensagem.textContent =
                "Aguardando o segundo jogador entrar...";

        } else if (!estado.rodadaFinalizada) {
            pediuNova = false;
            botaoNovaRodada.disabled = true;

            if (estado.euJoguei) {
                botoes.forEach(botao => botao.disabled = true);
                mensagem.textContent =
                    "Jogada enviada! Aguardando o adversário...";
            } else {
                mensagem.textContent =
                    "Adversário conectado! Escolha sua jogada.";

                botoes.forEach(botao => botao.disabled = false);
            }

        } else {
            botoes.forEach(botao => botao.disabled = true);
            botaoNovaRodada.disabled = pediuNova;

            const adversario = estado.jogadaAdversario
                ? estado.jogadaAdversario.toLowerCase()
                : "";

            if (estado.resultado === "VITORIA") {
                mensagem.textContent =
                    `Você venceu! O adversário escolheu ${adversario}.`;

            } else if (estado.resultado === "DERROTA") {
                mensagem.textContent =
                    `Você perdeu! O adversário escolheu ${adversario}.`;

            } else {
                mensagem.textContent =
                    `Empate! Os dois escolheram ${adversario}.`;
            }
        }

    } catch (erro) {
        mensagem.textContent = erro.message;
    } finally {
        consultando = false;
    }
}

botoes.forEach(botao => {
    botao.disabled = true;

    botao.addEventListener("click", () => {
        jogar(botao.id.toUpperCase());
    });
});

botaoNovaRodada.addEventListener("click", async () => {
    if (idJogador === null) return;

    try {
        pediuNova = true;
        botaoNovaRodada.disabled = true;
        await requisicao(`/nova-rodada?id=${idJogador}`);

        botoes.forEach(botao => botao.disabled = true);

        mensagem.textContent =
            "Solicitação de nova rodada enviada. Aguardando o adversário...";

        consultarEstado();

    } catch (erro) {
        pediuNova = false;
        botaoNovaRodada.disabled = false;
        mensagem.textContent = erro.message;
    }
});

if (botaoConectarApi && apiInput) {
    const reconectar = () => {
        const novaUrl = normalizarUrlApi(apiInput.value);
        if (novaUrl) {
            apiBase = novaUrl;
        }
        entrar();
    };

    botaoConectarApi.addEventListener("click", reconectar);
    apiInput.addEventListener("keydown", evento => {
        if (evento.key === "Enter") {
            reconectar();
        }
    });
}

function encerrarSessao() {
    if (idJogador !== null && !saiu && apiBase) {
        saiu = true;
        fetch(`${apiBase}/sair?id=${idJogador}`, {
            keepalive: true
        }).catch(() => {});
    }

    if (intervaloConsulta !== null) {
        clearInterval(intervaloConsulta);
        intervaloConsulta = null;
    }
}

window.addEventListener("pagehide", encerrarSessao);
window.addEventListener("beforeunload", encerrarSessao);

entrar();
