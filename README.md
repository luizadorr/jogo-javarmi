# Pedra, Papel e Tesoura com Java RMI

Jogo para 2 jogadores remotos. O servidor RMI (`JogoServidor`) é o árbitro da partida, e os jogadores podem jogar tanto pela interface web (`frontend/` + `ApiHttp`) quanto pela GUI desktop em Swing (`JogoCliente`).

> **Requisito:** JDK 14+ (usa `switch` com setas).

---

## 1. Compilar o projeto

Na raiz do repositório, execute:

```bash
javac -d out src/jogo/*.java
```

---

## 2. Como executar em 2 máquinas (Passo a passo)

Existem duas formas principais de jogar em computadores diferentes na mesma rede:

### Opção A — Frontend Web (mais simples: só a Máquina 1 roda Java)

Nesta opção, a **Máquina 1** hospeda o servidor RMI e a API HTTP (que já entrega a página do jogo), e a **Máquina 2** só precisa abrir o navegador.

#### Na Máquina 1 (Servidor / Jogador 1)
1. **Descubra o IP da Máquina 1** na rede local:
   - Windows: `ipconfig` (procure por *Endereço IPv4*, ex.: `192.168.1.10`)
   - Linux/macOS: `hostname -I` ou `ip addr`
2. **Libere a porta TCP `8080`** no firewall da Máquina 1 para conexões da rede local.
3. **Compile** o projeto (se ainda não compilou):
   ```bash
   javac -d out src/jogo/*.java
   ```
4. **Terminal 1 — Inicie o servidor RMI:**
   ```bash
   java -cp out jogo.JogoServidor
   ```
   Deve exibir: `Servidor pronto (registry 1099, objeto 1100).`
5. **Terminal 2 — Inicie a API HTTP:**
   ```bash
   java -cp out jogo.ApiHttp
   ```
   O terminal mostrará as URLs disponíveis, por exemplo:
   ```text
   API HTTP iniciada na porta 8080 (RMI: localhost:1099).
   Acesse localmente: http://localhost:8080
   Acesse na rede:    http://192.168.1.10:8080
   ```
   *(Se a porta `8080` já estiver em uso na máquina, a API tentará automaticamente as portas `8081` até `8090` e exibirá a porta escolhida.)*
6. **Abra o navegador** na Máquina 1 e acesse:
   ```text
   http://localhost:8080
   ```

#### Na Máquina 2 (Jogador 2)
1. **Não precisa rodar nada no terminal** — basta estar na mesma rede que a Máquina 1.
2. **Abra o navegador** e acesse a URL exibida no terminal da Máquina 1 (trocando pelo IP e porta reais):
   ```text
   http://192.168.1.10:8080
   ```
   *(Alternativa: se você abrir o arquivo `frontend/index.html` diretamente na Máquina 2 e aparecer o campo **Endereço da API**, digite `http://192.168.1.10:8080` e clique em **Conectar**.)*

---

### Opção B — Cliente Swing ou `ApiHttp` rodando também na Máquina 2 (RMI pela rede)

Use esta opção se quiser rodar `JogoCliente` (Swing) ou sua própria instância de `ApiHttp` na Máquina 2 conectando diretamente ao RMI da Máquina 1.

#### Na Máquina 1 (Servidor / Jogador 1)
1. **Descubra o IP da Máquina 1** na rede local (ex.: `192.168.1.10`).
2. **Libere no firewall** da Máquina 1 as portas TCP **`1099`** (registry RMI) e **`1100`** (objeto remoto).
3. **Compile** o projeto:
   ```bash
   javac -d out src/jogo/*.java
   ```
4. **Inicie o servidor RMI passando o IP da Máquina 1 como 2º argumento:**
   ```bash
   java -cp out jogo.JogoServidor 1099 192.168.1.10
   ```
5. **Entre como Jogador 1** na própria Máquina 1 (em outro terminal):
   - Pelo cliente Swing:
     ```bash
     java -cp out jogo.JogoCliente localhost 1099
     ```
   - **Ou** pelo frontend web:
     ```bash
     java -cp out jogo.ApiHttp
     ```
     e acesse `http://localhost:8080` no navegador.

#### Na Máquina 2 (Jogador 2)
1. **Compile** o projeto na Máquina 2:
   ```bash
   javac -d out src/jogo/*.java
   ```
2. **Conecte-se ao servidor da Máquina 1** usando uma das opções:
   - **Pelo cliente Swing:**
     ```bash
     java -cp out jogo.JogoCliente 192.168.1.10 1099
     ```
   - **Pelo frontend web (rodando `ApiHttp` localmente na Máquina 2):**
     ```bash
     java -cp out jogo.ApiHttp 192.168.1.10 1099
     ```
     e acesse `http://localhost:8080` no navegador da Máquina 2.

---

## 3. Testar no mesmo computador

1. Compile: `javac -d out src/jogo/*.java`
2. Terminal 1: `java -cp out jogo.JogoServidor`
3. Terminal 2: `java -cp out jogo.ApiHttp`
4. Abra `http://localhost:8080` em **duas abas/janelas** do navegador (ou rode `java -cp out jogo.JogoCliente` duas vezes).

---

## 4. Referência rápida de argumentos

- `jogo.JogoServidor [porta=1099] [ip-publico]`
- `jogo.JogoCliente [host=localhost] [porta=1099]`
- `jogo.ApiHttp [porta-http=8080] [host-rmi=localhost] [porta-rmi=1099]`
  - Também aceita o host RMI primeiro: `java -cp out jogo.ApiHttp <host-rmi> [porta-rmi=1099] [porta-http=8080]`

---

## 5. Regras e solução de problemas

- **Regras:** Pedra > Tesoura > Papel > Pedra. Uma nova rodada começa quando os dois jogadores clicam em **Nova rodada**.
- **Erro de conexão na Máquina 2:** verifique se os dois computadores estão na mesma rede, se o IP informado é o da Máquina 1 e se o firewall permite a porta `8080` (Opção A) ou `1099`/`1100` (Opção B).
- **Partida cheia / timeout:** o servidor aceita apenas 2 jogadores por vez e desconecta automaticamente um jogador após 20 segundos sem atividade. Se precisar reiniciar, feche a aba do jogador anterior ou reinicie o `JogoServidor`.

---
### obs
- Recompilar o Java antes de rodar (javac -d out src/jogo/*.java), já que aqui neste ambiente não há javac instalado para testar a compilação.
- Firewall / rede: na Máquina 1, liberar a porta TCP 8080 (se a Máquina 2 acessar http://<IP-DA-MAQUINA-1>:8080 pelo navegador) — ou liberar 1099/1100 e passar o IP no 2º
  argumento do JogoServidor caso rode a ApiHttp também na Máquina 2.
- Limite de 2 jogadores: não deixar outro cliente Swing ou outra aba aberta ocupando as duas vagas (senão o servidor retorna "A partida já está cheia.", agora já em JSON
  válido na tela).