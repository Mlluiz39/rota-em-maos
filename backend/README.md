# Painel do gestor · Go

Para publicar em uma VPS com HTTPS, systemd, Caddy e backup, siga [`DEPLOY.md`](DEPLOY.md).

Backend em Go do SaintDeni Rotas. Substitui o protótipo Python mantendo os mesmos endpoints, as mesmas credenciais e o mesmo banco SQLite — o aplicativo Android **0.27.0** é compatível com a mesma API.

## O que muda em relação ao Python

- **Binário único**, sem instalar Python no servidor.
- **Painel em tempo real por SSE**: a página recebe uma revisão assim que o celular envia e busca o fragmento atualizado; não recarrega a cada 20 s.
- **Acompanhamento ao vivo por SSE**: a posição chega assim que o aparelho envia; o mapa recarrega no máximo a cada 15 s.
- **SQLite em WAL** com `busy_timeout` e escrita serializada, adequado a 6 motoristas.
- **Sessão por cookie** assinado depois do login Basic, para o `EventSource` funcionar sem reenviar a senha.
- **Cache de credenciais** por `mtime`: não lê `acesso.json` do disco em toda requisição.
- **Mesma API**: `POST /api/rota`, `POST /api/conexao`, `GET /api/posicao`, `GET /api/painel`, `GET /`, `GET /acompanhar`, `GET /relatorios`.

## Compilar

Requer Go 1.24 ou superior.

```sh
cd backend
go build -o painel .
```

## Primeira execução

```sh
cd backend
./painel init --name "Motorista 1"
./painel serve
```

O painel fica em `http://127.0.0.1:8765`. Ele abre na tela de login; entre com usuário **gestor** e a senha do campo `gestor` em `data/acesso.json`. A sessão dura 12 horas e há link **Sair**.

Cadastre os outros cinco motoristas, cada um com um código próprio. Também é possível cadastrar e remover motoristas pela tela **`/parear`**; a remoção tira o acesso, mas mantém o histórico de rotas. Nomes que ficaram sem acesso aparecem em **Histórico de aparelhos antigos**, com o botão **Remover histórico**.

```sh
./painel add-device --name "Motorista 2"
./painel add-device --name "Motorista 3"
./painel add-device --name "Motorista 4"
./painel add-device --name "Motorista 5"
./painel add-device --name "Motorista 6"
```

Para remover o acesso sem apagar o histórico:

```sh
./painel remove-device --name "Motorista 6"
```

As chaves longas e os códigos de 6 dígitos ficam em `data/acesso.json` (permissão `0600`). Não versione essa pasta. Abra **`/parear`** no painel para ver os códigos.

## Reaproveitar os dados do backend Python

Pare o servidor Python, faça backup de `app/backend/data` e aponte o Go para a mesma pasta:

```sh
cd backend
./painel serve --data ../app/backend/data
```

O schema da tabela `routes` é idêntico. O Go abre o banco em WAL na primeira execução. Se quiser começar limpo, use a pasta `data` padrão.

## Conectar o Android

Com o celular por USB e depuração USB autorizada:

```sh
adb reverse tcp:8765 tcp:8765
```

Abra **`/parear`** no navegador do gestor, copie o **código de 6 dígitos** do aparelho e, no app, use **Mais → Painel do gestor**, endereço `http://localhost:8765` e esse código. Toque em **Conectar**. Repita para os seis celulares.

O código funciona como uma senha curta; o token longo antigo continua aceito para compatibilidade. Se um código vazar, use **Gerar novo código** em `/parear`; o celular antigo para de enviar até receber o novo. Tentativas erradas são limitadas a 12 por minuto por IP.

Fora do USB, use um domínio HTTPS com proxy reverso para `127.0.0.1:8765` e informe esse endereço no app.

## Layout

O painel segue o design **Saint Deni — Sage & Espresso** (`backend/web/stitch_painel_de_gest_o_de_frotas/`): sidebar, cartões de resumo, mapa da rota ativa, motoristas conectados e linha do tempo de paradas. O CSS é próprio, embutido no binário, sem Tailwind/CDN; as fontes usam a pilha do sistema e o mapa é o embed do OpenStreetMap.

A aba **Relatórios** está disponível em `/relatorios`, com o mesmo layout: resumo, filtros por rota, abas **Viagens e Paradas** / **Caixas e Telas** e detalhe da viagem.

## Relatórios

- O backend grava um ponto em `route_points` a cada localização nova recebida; o histórico é usado na contagem de pontos e no detalhe.
- O app **0.23.3** envia o **id do cliente**, o **endereço** e a **forma de pagamento** de cada parada. Snapshots antigos continuam válidos: pagamento vazio aparece como “Não informado”.
- `/relatorios` mostra viagens, paradas atendidas, recebimentos, pontos GPS, métodos de pagamento, caixas/telas, a linha do tempo e o **histórico de alterações**. O **Imprimir / PDF** usa o formato consolidado do exemplo, com uma seção por rota. O botão **PDF do dia** filtra pelo dia escolhido (padrão: hoje), imprime apenas as rotas desse dia e mantém o filtro nos links de CSV e no seletor de rotas.
- `route_versions` guarda uma versão quando muda algo operacional (rota, paradas, status, pagamento, valores). Apenas a posição mudando não cria versão: isso fica em `route_points`.
- `stop_events` guarda cada alteração de parada com data, cliente, campo, valor anterior e novo. O detalhe da viagem mostra as últimas 30 alterações.
- **Baixar CSV** exporta uma linha por parada no mesmo formato do relatório impresso: data, rota, saída, número, cliente, situação, pagamento, entrega, chegada, observação do cliente, observação da entrega e telas à noite. **Resumo CSV** exporta uma linha por viagem; na aba **Caixas e Telas**, o download sai como resumo de embalagens por viagem. Os arquivos usam UTF-8 com BOM e separador `;`.
- **Pontos CSV** baixa o histórico de GPS da viagem selecionada; **Histórico CSV** baixa as alterações de parada dessa viagem.
- **Imprimir / PDF** gera o relatório consolidado no layout do PDF de exemplo: cabeçalho SaintDeni, rotas em maiúsculas, cartões numerados por parada, situação de pagamento, entrega/chegada, observações e caixas/telas. As rotas saem em ordem cronológica e as paradas na ordem real de chegada (quem ainda não foi visitado fica no fim).
- **Editar** abre a viagem e todas as paradas para corrigir nome, endereço, situação, pagamento, dinheiro, caixas, telas, faltas, observações e horários; **Salvar alterações** grava e registra a mudança na auditoria.
- Clique no **nome do cliente** na linha do tempo para abrir o histórico consolidado dele, com totais e botões **Baixar CSV** e **Imprimir / PDF**.
- **Apagar viagem** remove a viagem selecionada com pontos e auditoria; **Limpar relatórios** remove todo o histórico. As duas ações pedem confirmação e são irreversíveis.
- O filtro por rota e a seleção da viagem são feitos por query string; o painel ao vivo continua em `/`.

## App do motorista (PWA)

O motorista acessa `/app/` no mesmo domínio, entra com o código de 6 dígitos e instala como PWA. Funciona offline para a saída e as visitas; o envio usa os mesmos endpoints de rota/auditoria. Rotas habituais ficam em `route_templates`/`route_template_items` por aparelho, e a carga do dia é salva nos campos `planned*`/`loaded*` das paradas. O cadastro de clientes da PWA usa `/api/motorista/clientes`; o histórico usa `/api/motorista/historico` e a impressão/PDF (de uma saída ou consolidada do dia de trabalho) é feita pelo navegador. O rastreamento é por visita e última localização, não por GPS contínuo em segundo plano.

Os arquivos da PWA são os mesmos para `/motorista/` (escopo legado) e `/app/` (escopo atual), com URLs relativas. A versão é definida apenas em `pwaVersion` (`pwa.go`) e injetada nas URLs do shell, no registro do service worker e nos nomes de cache; incremente-a ao publicar mudanças no app do motorista. Cada service worker remove apenas os caches do seu próprio escopo.

## Tempo real

- **Painel**: `GET /api/events` mantém uma conexão SSE aberta. Cada `POST /api/rota` grava no SQLite e publica uma revisão; o navegador busca `GET /api/painel` com a seleção atual e troca os cartões e a linha do tempo. Se o SSE cair, há fallback de atualização a cada 5 s.
- **Acompanhar**: `GET /api/events?motorista=...&rota=...` recebe a posição daquela rota. O texto e o status atualizam a cada envio; o mapa é recarregado no máximo a cada 15 s para poupar tiles e bateria.
- **Heartbeat** a cada 20 s mantém a conexão viva atrás de proxy.
- O cliente lento é descartado do evento, sem travar o servidor.

## Deploy sugerido

Mantenha o Go escutando só em loopback e coloque Caddy ou Nginx na frente com HTTPS:

```sh
./painel serve --addr 127.0.0.1:8765 --data /var/lib/saintdeni
```

No Nginx, desligue o buffer para o SSE não segurar os eventos:

```nginx
location / {
    proxy_pass http://127.0.0.1:8765;
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_set_header Host $host;
    proxy_buffering off;
    proxy_read_timeout 1h;
}
```

Exemplo de unidade systemd:

```ini
[Unit]
Description=SaintDeni painel
After=network.target

[Service]
User=saintdeni
WorkingDirectory=/opt/saintdeni
Environment=TZ=America/Sao_Paulo
ExecStart=/opt/saintdeni/painel serve --data /var/lib/saintdeni --addr 127.0.0.1:8765
Restart=always
NoNewPrivileges=true
PrivateTmp=true

[Install]
WantedBy=multi-user.target
```

Backup: pare o serviço ou use `sqlite3 /var/lib/saintdeni/rotas.db ".backup ..."`; copie `acesso.json` junto.

## Testes

```sh
cd backend
go test ./...
go vet ./...
```

Os testes cobrem validação do payload, preservação da posição mais nova, autenticação Basic/Bearer/cookie, painel, SSE do painel e SSE da posição ao vivo.
