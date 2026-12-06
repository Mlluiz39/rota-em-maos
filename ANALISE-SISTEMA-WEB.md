# Análise: transformar o SaintDeni Rotas em sistema web com rastreamento em tempo real

**Data:** 04/12/2026  
**Tipo:** análise técnica e de produto (sem implementação)  
**Base:** código deste repositório — app Android 0.20.1, banco SQLite v8, backup JSON v6 (aceita v1–v8) — e documentação do `README.md` / `VALIDACAO.md`.

**Complementos:** [ANALISE-SIMPLICIDADE-MOTORISTA.md](ANALISE-SIMPLICIDADE-MOTORISTA.md) — como deixar o app simples para quem dirige; [ANALISE-FECHAMENTO-COBRANCA.md](ANALISE-FECHAMENTO-COBRANCA.md) — resumo do dia e cobrança; [ANALISE-OPERACAO-CAIXAS-TELAS.md](ANALISE-OPERACAO-CAIXAS-TELAS.md) — caixas, telas e nota fiscal.

---

## Premissas

- Operação da SaintDeni (confeitaria/pães), com **3 a 20 motoristas** e possivelmente mais de um veículo.
- O gestor usa **navegador no computador**; o motorista usa **celular Android**.
- O motorista continua precisando trabalhar **sem internet** em parte do dia (galpão, rua, subsolo).
- O objetivo é **operação interna**, não vender um SaaS para outras empresas — pelo menos não na primeira fase.
- "Tempo real" aqui significa **latência de 5 a 30 segundos**, não milissegundos. Nenhum sistema de GPS entrega posição instantânea com bateria e rede reais.

Se alguma premissa estiver errada (por exemplo, motoristas com iPhone ou aparelhos pessoais), a recomendação muda em pontos específicos — ver seção 15.

---

## 1. Resumo executivo

"Transformar isso em sistema web" não é portar o aplicativo para o navegador. É separar o produto em **três camadas**:

1. **App do motorista** (celular): coleta a posição, executa a entrega e funciona offline.
2. **Painel web do gestor** (navegador): vê o mapa ao vivo, despacha, cobra o acerto e consulta o histórico.
3. **Backend**: identidade, empresa, dados, sincronização e transmissão em tempo real.

O mapa é a parte fácil. Os quatro bloqueios reais são:

- **Localização contínua em segundo plano**: o app usava um `Service` comum, sem `startForeground`; a versão 0.23 implementou um **foreground service de localização** com notificação permanente. O bloqueio original está resolvido no app; falta validar em campo com tela apagada/Waze e em fabricantes agressivos.
- **Identidade e multiempresa**: hoje não há login, empresa, motorista nem veículo. Tudo precisa de `company_id`, `driver_id`, `shift_id` e permissões.
- **Sincronização offline-first**: o SQLite local é a única verdade. No sistema novo ele continua sendo a verdade **no aparelho**, mas precisa de fila de envio, idempotência e resolução de conflito.
- **Custódia e acerto**: com vários motoristas, embalagens e dinheiro deixam de ser "um saldo do cliente" e passam a ser **custódia por motorista/veículo**, com transferência, conferência cega e acerto no fim do turno.

**Recomendação:** manter o app **nativo Android** e evoluí-lo; criar **backend + painel web** novos. **Não** usar PWA como mecanismo único de rastreamento do motorista: navegador não tem foreground service e o rastreamento morre com a tela apagada — no iOS é ainda mais restrito.

**Esforço realista (uma pessoa, tempo integral):**

| Entrega | Prazo |
|---|---|
| MVP de rastreamento + despacho (login, mapa ao vivo, atribuição, app sincronizando) | **7 a 10 semanas** |
| Paridade operacional (entregas, embalagens, pagamentos, notas, PDFs, fechamento) | **+6 a 8 semanas** (13 a 18 no total) |
| Produto SaaS multiempresa, com cobrança e onboarding | **5 a 7 meses** |

**Custo de infraestrutura:** aproximadamente **US$ 20 a 90/mês** para 10–50 motoristas, dependendo de banco gerenciado, tiles e monitoramento. O custo dominante é desenvolvimento, não servidor.

---

## 2. O que existe hoje (e o que isso implica)

| Camada | Como está no repositório | Consequência para o sistema web |
|---|---|---|
| **Produto** | App Android pessoal, um usuário, sem conta e sem servidor próprio (`README.md`) | Falta o conceito de empresa, gestor, motorista, veículo e turno |
| **Interface** | Java nativo, `MainActivity.java` com ~1.673 linhas, quatro abas | Não há front-end web; a lógica de negócio está acoplada à Activity |
| **Dados** | SQLite `routes.db` v8, 10 tabelas (`clients`, `trips`, `points`, `stops`, `routes`, `route_clients`, `movements`, `invoices`, `invoice_items`, `products`) | O schema é bom ponto de partida, mas é single-tenant e sem `driver_id` |
| **Backup** | JSON local, versão 6 gravada, aceita 1–8, com validação e transação | Serve para migrar o cadastro; não é sincronização |
| **Rastreamento** | `TrackingService` é um `Service` comum; sem `startForeground`; `stopWithTask="true"`; intervalo de ~5 s; filtros em `TrackRules` | O Android interrompe quando o app sai da frente; não há upload de pontos |
| **Mapa** | osmdroid 6.1.20 + tiles raster do OpenStreetMap; OSRM público de demonstração (até 24 destinos) | Serve para protótipo, não para painel de frota em produção |
| **Operação** | Entregas, carga do dia, saldos de embalagens (ledger), pagamentos, notas com assinatura, PDFs | É o diferencial do produto; precisa ser preservado e centralizado |
| **Segurança** | Sem autenticação; backup não criptografado; repositório público | Inaceitável para dados de vários clientes/motoristas; exige auth, RBAC e LGPD |

### O que já está bom e deve ser preservado

- **Offline-first**: o motorista consegue trabalhar sem rede; isso não pode ser perdido.
- **Filtros de GPS** (`TrackRules`): precisão, idade do fix, ruído e saltos já estão resolvidos e testados.
- **Ledger de movimentações**: saldo calculado a partir de eventos, nunca um número solto — é a base correta para custódia multi-motorista.
- **Confirmação de chegada pelo motorista**: geofence sugere, mas quem confirma é a pessoa. Não automarcar entrega por proximidade.
- **Nota com assinatura e PDF**: diferencial operacional que um app de rastreamento genérico não tem.
- **Testes**: dezenas de testes unitários no `app/src/test` (36 na validação 0.19); vários podem virar especificação do backend.

### O que precisa mudar

- `Service` → **foreground service** com tipo `location`, notificação e início explícito no turno; declarar `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION` e `POST_NOTIFICATIONS`.
- `stopWithTask="true"` → `false`, com ação **Encerrar turno** na notificação; deslizar o app da lista não pode matar o rastreamento por acidente.
- SQLite local → SQLite local **+ outbox + sincronização** com o servidor.
- "Um percurso aberto" → **várias saídas simultâneas**, uma por motorista, com trava no servidor.
- `clients` globais → clientes **por empresa**, com ID legado para migração.
- PDF gerado no aparelho → PDF **também no servidor** (auditoria e consistência), mantendo o local como fallback.
- OSRM público → **instância própria** ou provedor com contrato; tiles raster → **vetoriais**.
- **Push (FCM)** para "rota alterada" e recados do gestor; sem isso, o motorista só descobre a mudança no próximo sync.
- **Mapa offline opcional**: o rastreamento funciona sem rede, mas os tiles não. Se o motorista precisa de mapa em área sem sinal, baixar um pacote da região (respeitando o limite do provedor) ou aceitar mapa online com rastreamento offline.

---

## 3. O que muda quando há vários motoristas

| Hoje (um motorista) | Com N motoristas | Impacto técnico |
|---|---|---|
| Um usuário, um aparelho | Empresa, gestor, motorista, veículo | `companies`, `users`, `drivers`, `vehicles`, RBAC |
| Um itinerário aberto por vez | Várias saídas ao mesmo tempo | `trips.driver_id`, trava de atribuição, turno |
| Saldo de embalagem por cliente | Custódia por motorista e por veículo | `movements.driver_id`, transferências, conferência cega, acerto |
| Dinheiro recebido "no app" | Cada motorista presta contas do que recebeu | `cash_expected`, `cash_counted`, divergência, depósito |
| Histórico no aparelho | Histórico central da operação | Sync, retenção, auditoria, backup |
| Mapa local | Mapa ao vivo de toda a frota | Ingestão, última posição, SSE/WebSocket |
| PDF no celular | Relatório consolidado do dia | Object storage, geração no servidor |
| Sem escala | Férias, folga, substituição, troca de veículo | `shifts`, handover, trilha de auditoria |

**Ponto crítico:** o sistema atual trata "embalagem" como um saldo do cliente. Na operação com vários motoristas, a pergunta "quantas telas estão com o João?" é tão importante quanto "quantas telas estão na Padaria Central?". O ledger precisa de duas dimensões: **cliente** e **custodiante** (motorista/veículo). Sem isso, não fecha o dia.

---

## 4. Decisão principal: onde roda o app do motorista?

| Opção | Vantagens | Limitações | Veredito |
|---|---|---|---|
| **PWA / web puro** | Sem instalação; um código; atualização imediata | Sem foreground service; o navegador suspende a geolocalização com a tela apagada ou outra aba em foco; no iOS é ainda mais restrito; sem GPS confiável em turno inteiro | **Não serve como rastreamento principal** |
| **App nativo Android** | Foreground service, GPS em segundo plano, fila offline, sensores, bateria controlável | Só Android; distribuição por APK/Play/MDM; duas bases de código se houver iOS | **Recomendado** — e o app atual já é nativo |
| **Híbrido (Capacitor/Flutter)** | Um código para Android e iOS; plugins nativos de localização | Complexidade de plugin, desempenho, manutenção dupla de bridge; o app Java atual teria de ser reescrito | Só se iOS for requisito já |
| **App de terceiros (ex.: Traccar Client)** | Pronto, testado, envia localização para um servidor | Não executa a entrega, a nota, o pagamento nem a custódia; visual genérico | Bom para **prova de conceito**, não para o produto todo |

### A resposta honesta sobre "tudo web"

- **Painel do gestor:** sim, web é o lugar certo.
- **App do motorista:** não. Um PWA pode até abrir a tela de atendimento, mas não sustenta o rastreamento de um turno de 8 horas com o celular no bolso. O navegador não tem o equivalente ao `foregroundServiceType="location"` do Android; quando a tela apaga, a página é suspensa. No iOS, Safari suspende a geolocalização em segundo plano e não há API de geofencing utilizável.

Isso não impede uma **segunda interface web leve** para o motorista (check-in, consulta de rota) quando ele estiver com o app aberto. Mas o rastreamento precisa do app nativo.

**Nuance importante de permissão:** no Android, um foreground service de localização **iniciado com o app visível** continua recebendo posição com a tela apagada e o app em segundo plano — o sistema classifica isso como *foreground location*. Na prática, o MVP **não precisa necessariamente** de `ACCESS_BACKGROUND_LOCATION`, o que reduz bastante o atrito com a Play Store. A contrapartida é que, se o processo for morto pelo fabricante, não há reinício garantido: o painel mostra "última posição" e o app orienta a reabrir. Para reinício automático após reboot ou rastreamento com o app fechado, aí sim entram background location, `BOOT_COMPLETED` e mais política.

> Em 2026, apps que targetem o Android 17 (API 37) e só precisem de localização pontual devem usar o **botão de localização** (sessão). Rastreamento contínuo de turno é outro caso, coberto pelo foreground service — mas vale conferir a política se o app também oferecer um check-in avulso.

> Referências: [permissões de localização no Android](https://developer.android.com/develop/sensors-and-location/location/permissions) e [início de foreground service](https://developer.android.com/develop/background-work/services/fgs/launch).

---

## 5. Arquitetura recomendada

```
┌──────────────────────────────────┐          ┌───────────────────────────────────┐
│ App Android do motorista         │          │ Painel web do gestor              │
│ • GPS em foreground service      │          │ • mapa ao vivo, despacho, acerto  │
│ • SQLite local + fila (outbox)   │          │ • entregas, embalagens, notas     │
│ • login, turno, rota atribuída   │          │ • relatórios e auditoria          │
└───────────────┬──────────────────┘          └─────────────────▲─────────────────┘
                │ HTTPS — lote de pontos, eventos, idempotência  │ SSE (ou WS)
                ▼                                                │
        ┌────────────────────────────────────────────────────────┴──────┐
        │ API — auth, tenancy, sync, ingestão, regras, relatórios       │
        │                                                               │
        │  ├── PostgreSQL + PostGIS   (fonte da verdade, geoespacial)   │
        │  ├── Redis                  (última posição, cache, pub/sub)  │
        │  ├── Object storage         (assinaturas, fotos, PDFs)        │
        │  └── Worker                 (geofence, ETA, alertas, retenção)│
        └───────────────────────────────────────────────────────────────┘
```

### Por que essa divisão

- **App offline-first**: a rede do entregador é instável; o app não pode depender do servidor para registrar uma entrega.
- **Servidor como fonte da verdade da operação**: o gestor precisa ver o consolidado, e o histórico não pode viver só no celular.
- **PostGIS**: consultas "quem está perto do cliente X", "qual motorista passou por aqui", "distância até a parada" ficam triviais e indexadas.
- **SSE em vez de WebSocket no MVP**: o painel só **recebe** atualizações; SSE é mais simples, funciona atrás de proxy (com buffering desligado) e não exige protocolo bidirecional. WebSocket só se houver chat/comando em tempo real.
- **Monólito + um worker**: 10–50 motoristas geram dezenas de mensagens por segundo, não milhares. Microserviços, Kafka e Kubernetes seriam over-engineering.

### Dimensionamento

- 1 VPS com 4 vCPU/8 GB roda API, Postgres, Redis e worker para dezenas de motoristas.
- Se o banco for gerenciado (Neon/Supabase/RDS), o VPS fica só com API e worker.
- Guarde os pontos brutos por 30–90 dias e agregue depois; o volume é pequeno (ver seção 12).
- Observabilidade desde o piloto: Sentry, logs estruturados, métricas de atraso de ingestão e alerta quando um motorista fica sem sinal.

### 5.1 Stack: quatro caminhos

| Caminho | Stack | Prós | Contras | Quando usar |
|---|---|---|---|---|
| **A. TypeScript full-stack** | Next.js/React + Fastify ou NestJS + Drizzle/Prisma + PostgreSQL/PostGIS + Redis; deploy em VPS/Docker | Uma linguagem; UI rápida; ecossistema; fácil contratar | Menos "bateria inclusa" que Spring; exige disciplina de arquitetura | **Recomendado** para o produto |
| **B. Java/Kotlin** | Spring Boot + jOOQ/JPA + PostGIS + Redis | Tipagem forte; maduro; sinergia com o app Android em Java | Mais boilerplate; UI separada; ciclo mais lento | Se a pessoa mantenedora preferir JVM |
| **C. BaaS** | Supabase (Postgres/PostGIS, Auth, Storage, Realtime) ou Firebase | Semana 1 com login, banco e realtime; menos operação | RLS/geoespacial mais limitado; custo por uso; lock-in; menos controle de retenção | Piloto ou equipe mínima |
| **D. Rastreamento pronto** | Traccar (servidor) + Traccar Client + painel próprio para o negócio | Mapa ao vivo em 1–2 dias; geofence, relatórios, REST API | UI genérica; identidade/tenant duplicados; não cobre entrega, embalagem ou nota | Spike ou camada de rastreamento terceirizada |

**Recomendação:** A para o produto; C para um piloto de duas semanas se o tempo apertar; D para o spike de validação. Não misture A com D sem um plano claro de identidade — o mesmo motorista em dois bancos é fonte de dor.

**Mapa e rotas:** MapLibre GL JS + tiles vetoriais (OpenFreeMap, grátis e sem SLA; MapTiler a partir de ~US$ 30/mês; ou self-host). Roteamento: OSRM ou Valhalla self-hosted, ou provedor com contrato. O OSRM de demonstração não é infraestrutura de produção.

---

## 6. Fluxo de tempo real, ponta a ponta

1. **Início do turno**: o motorista abre o app, autentica (ou o aparelho já está pareado) e toca em **Iniciar turno**. O app abre a sessão no servidor e inicia o foreground service com notificação "Rastreamento ativo — SaintDeni".
2. **Coleta**: GPS a cada **10 s** e/ou **25 m** em movimento; a cada **60 s** quando parado. O filtro local reaproveita `TrackRules` (precisão, idade, salto, velocidade).
3. **Buffer local**: cada ponto vai para o SQLite local com um UUID. A posição nunca depende de rede.
4. **Envio em lote**: a cada **20–30 s** ou **20 pontos**, o app envia um `POST` com os pontos pendentes. Se falhar, backoff exponencial com jitter (2 s, 4 s, 8 s… até 5 min) e retry via `WorkManager` quando o app estiver fechado.
5. **Ingestão**: a API valida e grava:
   - rejeita `recorded_at` no futuro (> 2 min) e precisão > 200 m;
   - rejeita velocidade > 180 km/h (provável salto);
   - deduplica por `(driver_id, point_id)`;
   - grava `recorded_at` e `received_at` (para medir atraso);
   - atualiza `driver_last_position` e publica o evento.
6. **Fan-out**: o gateway SSE envia ao painel apenas a **última posição** de cada motorista, com throttle de 1 atualização a cada **2 s**. Não se transmite o ponto bruto para todos os clientes.
7. **UI**: o marcador interpola entre a posição anterior e a nova; o rótulo mostra **"há 8 s"**, não "agora". Depois de 90 s sem ponto, fica amarelo; depois de 5 min, cinza/"offline".
8. **Fim do turno**: o app encerra o foreground service, faz o flush final e o servidor fecha a sessão. A última posição permanece com o rótulo "offline desde HH:mm".

### Contrato mínimo de ingestão

```http
POST /v1/shifts/{shiftId}/points
Authorization: Bearer <device-token>
Content-Type: application/json

{
  "points": [
    {
      "id": "018f4c2e-7a1b-7c3d-9e0f-2a4b6c8d0e1f",
      "lat": -23.6671,
      "lon": -46.4612,
      "accuracy": 8.5,
      "speed": 6.2,
      "heading": 87,
      "recordedAt": "2026-12-04T18:21:35Z",
      "mock": false,
      "battery": 0.72
    }
  ]
}
```

Resposta:

```json
{
  "accepted": ["018f4c2e-7a1b-7c3d-9e0f-2a4b6c8d0e1f"],
  "rejected": [],
  "serverTime": "2026-12-04T18:21:40Z"
}
```

### Regras que evitam dor de cabeça

- **Idempotência**: o UUID do ponto é gerado no aparelho; reenvio não duplica.
- **Relógio**: o servidor usa `received_at` para ordenar e detectar skew; nunca confia cegamente no horário do aparelho.
- **Mock location**: o Android expõe `Location.isMock()`; o ponto entra marcado e o painel mostra um aviso — não se pune automaticamente.
- **Sem falso "tempo real"**: se o ponto tem 4 minutos de atraso, o painel mostra 4 minutos, não a hora do recebimento.
- **Fila com limite**: por exemplo, 50 mil pontos ou 72 horas; ao estourar, avisar o motorista e descartar os mais antigos com registro, nunca silenciosamente.
- **Compatibilidade de versões**: cada requisição carrega `app_version`; a API é versionada. Versões antigas continuam enviando pontos, mas recebem aviso de atualização — force update só quando houver mudança incompatível.

---

## 7. Modelo de dados

### Entidades principais

| Tabela | Papel |
|---|---|
| `companies` | Empresa/tenant |
| `users` | Login (gestor, despachante, motorista) |
| `drivers` | Vínculo do usuário com a empresa, veículo, matrícula |
| `vehicles` | Placa, modelo, capacidade |
| `shifts` | Turno: início, fim, motorista, veículo, dispositivo |
| `clients` | Clientes da empresa (nome, endereço, coordenada, observação) |
| `routes` / `route_stops` | Rota habitual (modelo) e ordem/pedido |
| `trips` | Saída do dia, atribuída a um motorista |
| `stops` | Parada da saída: cliente, ordem, estado, janela |
| `location_points` | Série temporal de posições (particionada) |
| `driver_last_position` | Uma linha por motorista, para o mapa ao vivo |
| `delivery_events` | Eventos imutáveis: chegou, entregou, parcial, fechado, recolheu, pagou |
| `movements` | Ledger de embalagens: abertura, deixado, recolhido, carregado, conferido, ajuste, transferência |
| `invoices` / `invoice_items` | Nota, itens, assinatura, conferência |
| `attachments` | Fotos, assinaturas, PDFs (metadados + object storage) |
| `audit_log` | Quem viu/alterou o quê, quando |

### Exemplo de série temporal

```sql
create table location_points (
  company_id  uuid not null,
  driver_id   uuid not null,
  shift_id    uuid not null,
  point_id    uuid not null,          -- gerado no aparelho
  recorded_at timestamptz not null,
  received_at timestamptz not null default now(),
  geom        geography(point, 4326) not null,
  accuracy_m  real,
  speed_mps   real,
  heading     real,
  is_mock     boolean not null default false,
  primary key (driver_id, point_id, recorded_at)
) partition by range (recorded_at);

create index on location_points using gist (geom);
create index on location_points (company_id, driver_id, recorded_at desc);

create table driver_last_position (
  driver_id   uuid primary key,
  company_id  uuid not null,
  shift_id    uuid,
  geom        geography(point, 4326) not null,
  recorded_at timestamptz not null,
  received_at timestamptz not null,
  accuracy_m  real,
  speed_mps   real,
  heading     real,
  battery     real,
  is_mock     boolean not null default false
);
```

### Por que eventos, e não só estado

O app atual já faz isso bem: `movements` é um ledger append-only e o saldo é calculado. No sistema web, mantenha a mesma filosofia para entregas e pagamentos:

- **Não sobrescreva** uma entrega confirmada. Correção é um novo evento com motivo.
- **Deduplique** por `(stop_id, client_event_id)`.
- **Derive** o estado da parada a partir dos eventos, para o painel e o app nunca divergirem.

Isso resolve o caso clássico: o motorista confirma no celular offline, o despachante confirma no painel, e os dois sincronizam depois. Com estado mutável, um sobrescreve o outro; com eventos, os dois são registrados e a regra de negócio decide.

### Isolamento por empresa

Se usar Supabase/Postgres com RLS:

```sql
alter table location_points enable row level security;

create policy tenant_isolation on location_points
  using (company_id = current_setting('app.company_id')::uuid);
```

Se usar API própria, aplique o filtro no repositório e **teste** com dois tenants: um teste que tenta ler dado de outra empresa e deve falhar. RLS é rede de segurança, não substituto de autorização.

### Retenção

- Pontos brutos: **30–90 dias** (configurável).
- Agregados por dia/motorista: **1–5 anos**.
- Financeiro (pagamentos, notas): conforme obrigação contábil/fiscal (buscar orientação contábil).
- Backups: criptografados, com prazo e teste de restauração.

---

## 8. Painel web do gestor

### Telas

1. **Ao vivo** — mapa + lista de motoristas.
   - Marcador com status: em movimento, parado, offline, atrasado, sem sinal.
   - Cartão do motorista: nome, veículo, turno, última posição ("há 12 s"), velocidade, parada atual, progresso (3/20), ETA, bateria, versão do app.
   - Filtros por rota, status e motorista; "seguir" um motorista; trilha do dia.
   - Não depender só de cor: ícone + texto, para acessibilidade e para quem é daltônico.
2. **Despacho** — atribuir rota, reordenar paradas, remanejar entre motoristas, cancelar, publicar.
   - Trava: uma saída só pode ter um motorista ativo; remanejar exige liberação explícita.
   - Se o motorista estiver offline, a alteração entra na fila e é aplicada no próximo sync; o app avisa "rota alterada".
3. **Rota / parada** — planejado vs. realizado; linha do tempo de eventos; comprovante (assinatura/foto); pagamento; embalagens.
4. **Fechamento do dia** — por motorista: entregas, caixa esperado, PIX/boleto, embalagens em custódia, divergências; botão de acerto; exportação.
5. **Cadastros** — clientes, rotas habituais, veículos, usuários, permissões.
6. **Relatórios** — dia/semana/mês; CSV/PDF; auditoria de acessos.

### Cuidados de UX

- **"Última atualização" sempre visível**; nunca fingir posição em tempo real.
- **Throttle visual**: no máximo uma atualização por motorista a cada 2 s; interpolar o marcador.
- **Histórico sob demanda**: não carregar o dia inteiro de pontos no mapa ao vivo; buscar ao abrir a rota.
- **Fuso e formato**: `America/Sao_Paulo`, datas `dd/MM HH:mm`, valores em BRL.
- **Mobile do gestor**: o painel pode ser responsivo para consulta rápida, mas o despacho completo é desktop.
- **Acessibilidade**: contraste, foco de teclado, textos alternativos nos ícones.

### Desempenho

- 50 motoristas: marcadores comuns do MapLibre dão conta; use camada de símbolos, não um componente React por ponto.
- 500+ motoristas: clustering, agregação por região e atualização por viewport.
- Não renderize a série histórica inteira; pagine e simplifique a geometria.

---

## 9. Regras de negócio multi-motorista

### Atribuição e turno

- Um motorista tem **no máximo um turno aberto** e **no máximo uma saída ativa**.
- O servidor é a autoridade: `POST /shifts/{id}/start` falha se já houver turno aberto.
- Transferência de turno (handover) é um evento explícito, com quem entregou e quem recebeu.
- Se o app ficar sem sinal, o turno continua local; ao sincronizar, o servidor reconcilia pela chave do turno.

### Custódia de embalagens

O ledger atual (`movements`) já tem os tipos `opening`, `loaded`, `left`, `collected`, `counted`, `adjust`. Para vários motoristas, acrescente:

- `driver_id` e `vehicle_id` em cada movimento;
- `transfer` (motorista A → motorista B, com assinatura ou confirmação dos dois);
- `return` (devolução ao depósito);
- saldo por **cliente** e por **custodiante**;
- conferência cega: o motorista conta sem ver o saldo calculado; o sistema compara depois.

Regra de ouro: **saldo é calculado, nunca editado**. Correção é ajuste com motivo, como já é hoje.

### Dinheiro

- Cada pagamento tem `driver_id`, `shift_id`, método e horário.
- No fechamento: `caixa_esperado = soma dos totais finais recebidos em dinheiro − troco/saídas`, `caixa_contado`, `divergência`.
- PIX/boleto entram como pendentes até a conciliação; boleto não é dinheiro na mão.
- O acerto gera um evento imutável e um comprovante; não se "zera" o caixa sem trilha.

### Notas e assinaturas

- Assinatura e foto vão para object storage com URL assinada; o banco guarda o caminho e o hash.
- PDF do dia pode ser gerado no servidor (consistência e arquivo central) e continua disponível no aparelho como fallback.
- Nota conferida e fechada não é editada; correção é uma nova versão com motivo.
- A nota é de **papel, por cliente/entrega**; **não há XML nem modelo por cliente**. O motorista digita o total do papel e marca as faltas (item, quantidade e motivo); a conferência é visual com o cliente. As faltas geram uma fila de **reposição** para a próxima entrega.
- A conferência registra **itens faltantes por item** (produto, quantidade, motivo) e o **desconto**; a cobrança usa o **total final** (nota − desconto). Modelo em [ANALISE-OPERACAO-CAIXAS-TELAS.md](ANALISE-OPERACAO-CAIXAS-TELAS.md).
- Emissão de NF-e é integração separada; a nota de conferência não é documento fiscal.
- Leitura de nota por foto (hoje com chave Gemini no aparelho): mantenha a chave local ou mova para o servidor. Se mover, proteja a chave, limite o uso por empresa e registre o custo — é a única chamada de IA do produto.

### Estados da parada

Reaproveite a máquina de estados atual e torne-a explícita:

```
pendente → a caminho → chegou → entregue
                              ├→ parcial
                              ├→ fechado
                              ├→ não realizada
                              └→ reagendada
```

Toda transição é um evento com autor, horário e (quando houver) coordenada. O painel deriva o estado; o app também.

---

## 10. Segurança, LGPD e relação de trabalho

> Não é parecer jurídico. Para operação com empregados, valide com advogado trabalhista e encarregado de dados (DPO).

### Segurança técnica

- **Autenticação**: senha com Argon2id; access token curto + refresh rotativo; 2FA para gestores.
- **Pareamento de aparelho**: o motorista entra uma vez e o dispositivo recebe um token revogável; troca de aparelho exige aprovação.
- **RBAC**: proprietário, gestor, despachante, motorista; motorista vê só os próprios dados.
- **Isolamento de tenant**: teste automatizado com dois tenants; RLS quando disponível.
- **TLS** em tudo; HSTS; rate limit; proteção contra replay; validação de payload.
- **Criptografia em repouso** no banco e no object storage; backups criptografados.
- **Auditoria**: quem viu histórico de localização, quem exportou, quem remanejou rota.
- **Segredos** em variável de ambiente/secret manager; nunca no repositório.
- **LGPD**: base legal, finalidade, minimização, transparência, retenção, acesso/correção, portabilidade, eliminação, segurança e resposta a incidente. Faça um **DPIA** para monitoramento de localização de trabalhadores.
- **Localização só no turno**: o app inicia e para com o turno; nada de rastrear fora do expediente. Indicador visível e política assinada.
- **Spoofing**: `is_mock`, velocidade impossível, saltos, Play Integrity (opcional); sinalizar para análise humana, não punir automaticamente.
- **Hospedagem**: se possível, região São Paulo (AWS `sa-east-1`, Supabase região SP ou outro provedor com região no Brasil).
- **Repositório público**: nunca versionar dados reais, backups ou chaves; o `README.md` já alerta, mas o histórico antigo precisa ser limpo.

### Retenção sugerida

| Dado | Prazo |
|---|---|
| Pontos brutos de localização | 30–90 dias |
| Trilha agregada por dia | 1–5 anos |
| Entregas e pagamentos | Conforme obrigação fiscal/contábil |
| Logs de acesso | 6–12 meses |
| Gravações/vídeos (se houver) | Definir com base na finalidade |

### Relação de trabalho

- Rastrear empregado durante o trabalho é possível, mas precisa de **transparência, proporcionalidade e finalidade**; fora do expediente é altamente questionável.
- Prefira rastrear **o turno e o veículo**, não a pessoa 24 horas.
- Comunique no contrato/política interna e no próprio app.
- Se houver terceirizados/agregados, trate a cláusula contratual e o consentimento/ciência.

---

## 11. Migração do app atual

O app atual tem dados reais e um formato de backup estável. A migração pode ser gradual:

1. **Exportar** o backup JSON do app (clientes, rotas, percursos, pontos, entregas, movimentações, notas).
2. **Importar** para uma tabela de staging, preservando o JSON original e um `legacy_id`.
3. **Mapear**:
   - `clients` → clientes da empresa; deduplicar por nome normalizado + raio de 50 m;
   - `routes` / `route_clients` → rota habitual e pedido;
   - `trips` / `stops` → saídas históricas (opcional);
   - `points` → histórico (opcional; ver abaixo);
   - `movements` → ledger, com `driver_id` do dono original;
   - `invoices` / `invoice_items` → notas e itens.
4. **Pontos históricos**: importar tudo pode inflar o banco sem uso imediato. Uma boa opção é importar só os percursos e paradas, guardar o JSON original em cold storage e, se necessário, importar os pontos sob demanda com downsampling (1 ponto a cada 30–60 s).
5. **Rodar em paralelo** por 2–4 semanas: app antigo continua funcionando; o novo sync é read-only ou espelho; comparar totais de entrega, caixa e embalagens.
6. **Cortar por motorista**, não de uma vez; manter o export/backup como plano B.
7. **Reaproveitar testes**: `TrackRulesTest`, `ContainersTest`, `PaymentTest`, `StoreTest` viram especificação do backend. Portar as regras puras (distância, precisão, saldo, divergência) evita regressão.

### Armadilhas da migração

- O backup não tem empresa nem motorista; será preciso definir o "dono" inicial.
- Os IDs são inteiros locais; o novo sistema deve usar UUID e guardar `legacy_id`.
- O backup pode ter **um** percurso aberto; o novo modelo permite vários.
- Datas em milissegundos; converter para `timestamptz` com fuso explícito.
- Dados pessoais no JSON: importar em ambiente controlado, com acesso restrito e prazo de descarte.

---

## 12. Roadmap, esforço e custo

### Trilha A — MVP de rastreamento + despacho (7 a 10 semanas, uma pessoa)

| Fase | Entrega | Estimativa |
|---|---|---|
| 0. Fundação | Repositório, CI, deploy, Postgres/PostGIS, auth, empresas/motoristas | 2 semanas |
| 1. App | Login/pareamento, turno, foreground service, outbox, sync, indicador de fila | 2–3 semanas |
| 2. Painel | Mapa ao vivo, lista de motoristas, detalhe da rota, histórico do dia | 2–3 semanas |
| 3. Piloto | 2 motoristas, 2 semanas de operação real, correções e ajuste de bateria | 1–2 semanas |

**Critério de sucesso do MVP:** o gestor abre o painel e vê cada motorista com posição de menos de 30 s, o motorista trabalha offline e nada de entrega se perde quando a rede volta.

### Trilha B — Paridade operacional (+6 a 8 semanas)

- Entregas e estados (parcial, fechado, não realizada, reagendada).
- Embalagens com custódia por motorista, transferência e conferência cega.
- Pagamentos, acerto de caixa, PIX/boleto.
- Notas com assinatura, itens, conferência e PDF no servidor.
- Relatórios do dia/semana, exportação, auditoria.
- Alertas: parado há muito tempo, fora da rota, sem sinal, atraso, divergência de caixa.

### Trilha C — SaaS (somente se for vender)

- Cadastro self-service, planos, cobrança, limites, onboarding, suporte.
- Multi-tenant endurecido, SLA, status page, backups por cliente.
- +4 a 6 meses sobre o MVP e custo operacional recorrente.

### Equipe

- 1 pessoa full-stack (painel + API + banco) e 1 pessoa Android; ou uma pessoa fazendo as duas pontas, com prazo maior.
- Designer/UX meio período para o painel.
- Teste de campo obrigatório com o aparelho real já usado no projeto (TECNO), incluindo tela apagada, economia de energia e área sem sinal.

### Custos mensais estimados (10–50 motoristas)

| Item | Custo |
|---|---|
| VPS (4 vCPU/8 GB) ou equivalente | US$ 10–25 |
| Postgres gerenciado | US$ 0–25 |
| Redis gerenciado | US$ 0–10 |
| Object storage (assinaturas/PDFs) | US$ 1–5 |
| Tiles vetoriais (OpenFreeMap grátis ou MapTiler) | US$ 0–30 |
| Domínio, TLS, monitoramento | US$ 5–30 |
| **Total** | **US$ 20–90/mês** |

Faixa típica; se todos os itens forem usados no limite superior (banco gerenciado maior, tiles pagos, monitoramento completo), pode passar de US$ 100/mês. Para 10 motoristas, o piso de US$ 20 é realista.

### Volume de dados

- 1 ponto a cada 10 s × 8 h = **2.880 pontos/motorista/dia**.
- 20 motoristas × 26 dias ≈ **1,5 milhão de pontos/mês**.
- Algumas centenas de MB/mês com índices; irrelevante para Postgres. A 5 s, dobra.
- O custo variável real é **mapa/rotas**, não o armazenamento de posições.

---

## 13. Riscos e mitigação

| Risco | Probabilidade | Impacto | Mitigação |
|---|---|---|---|
| Fabricante mata o foreground service (TECNO, Xiaomi, Samsung) | Alta | Alto | Teste no aparelho real; guia de economia de energia; notificação persistente; heartbeat; "última posição" honesta |
| Política da Play Store para localização em segundo plano | Média | Alto | Foreground service iniciado com o app visível; declarar tipo `location`; se público, preencher declaração e vídeo; distribuição interna/MDM como alternativa |
| Falta de internet no galpão/rua | Alta | Alto | Fila offline robusta, envio em lote, idempotência, indicador de pendências |
| Bateria | Média | Médio | Amostragem adaptativa (10–15 s em movimento, 60 s parado), filtro de distância, pausa em repouso |
| GPS impreciso/deriva | Alta | Médio | Filtro de precisão; sugerir chegada, nunca automarcar entrega; confirmação humana |
| Spoofing / mock location | Baixa–média | Médio | `is_mock`, velocidade impossível, atestado de integridade; sinalizar, não punir |
| Relógio do aparelho errado | Média | Médio | `received_at` do servidor; rejeitar futuro; medir skew |
| Conflito de estados (app offline + painel) | Média | Alto | Eventos imutáveis + idempotência; servidor autoritativo só para atribuição |
| Tiles/rotas sem contrato | Média | Médio | OpenFreeMap/MapTiler; OSRM/Valhalla próprio; nunca o OSRM de demonstração em produção |
| LGPD/trabalhista | Média–alta | Alto | Rastrear só no turno; transparência; DPIA; retenção; advogado |
| Escopo crescer sem parar | Alta | Alto | Fases com critério de aceite; MVP antes da paridade; feature flag |
| Custo de nuvem estourar | Baixa | Baixo | Alertas de orçamento; limites; consulted usage |

---

## 14. O que não fazer

- **Não** usar PWA como único rastreamento do motorista.
- **Não** começar por microserviços, Kafka ou Kubernetes para 10–50 motoristas.
- **Não** usar Firebase Realtime Database como banco geoespacial principal.
- **Não** usar o OSRM público de demonstração em produção.
- **Não** servir tiles raster do OSM em escala sem respeitar a política de uso.
- **Não** rastrear fora do turno nem esconder o rastreamento do motorista.
- **Não** automarcar entrega por geofence; a confirmação é humana.
- **Não** reescrever o app inteiro antes de validar o fluxo com dois motoristas.
- **Não** versionar dados reais, backups ou chaves no repositório público.
- **Não** construir SaaS multiempresa antes de provar a operação de uma empresa.

---

## 15. Decisões pendentes

1. Quantos motoristas e veículos? São empregados, familiares ou agregados?
2. Os aparelhos são da empresa ou pessoais (BYOD)? Só Android ou iOS também?
3. Distribuição: Play Store, APK interno ou MDM?
4. O painel precisa substituir entregas/embalagens/notas **ou** só rastrear e despachar na primeira fase?
5. Qual latência é aceitável: 5 s, 15 s ou 60 s? Isso muda bateria e custo.
6. O gestor precisa **reordenar/reatribuir** paradas em tempo real ou basta consultar?
7. Hospedagem: precisa ser no Brasil? Provedor preferido? Orçamento mensal?
8. Prazo e equipe disponíveis?
9. Vai vender para outras empresas (SaaS) ou é uso interno?
10. Quem é o responsável por dados/LGPD e qual o prazo de retenção?

---

## 16. Próximo passo sugerido

Três caminhos, em ordem de menor para maior compromisso:

1. **Spike de 1–2 dias (validação rápida)**: subir um Traccar + Traccar Client em um celular e um mapa simples; medir bateria, latência e comportamento com a tela apagada. Serve para provar o conceito sem escrever o produto.
2. **Especificação do MVP (1–2 dias)**: backlog, contrato da API, schema PostGIS, telas do painel e critérios de aceite. É o que eu faria antes de codar.
3. **Esqueleto funcional (1–2 semanas)**: monorepo com API + Postgres/PostGIS + painel MapLibre + simulador de motorista (GPS falso) para desenvolver o mapa ao vivo sem depender de campo.

Recomendação: **2 → 3**, com o spike 1 apenas se houver pressa em ver o mapa ao vivo. O simulador de motorista é especialmente útil: permite testar 20 motoristas, offline, atraso e alertas sem sair da mesa.

---

## Referências

- [Android — permissões de localização](https://developer.android.com/develop/sensors-and-location/location/permissions)
- [Android — iniciar foreground service](https://developer.android.com/develop/background-work/services/fgs/launch)
- [Google Play — localização em segundo plano](https://support.google.com/googleplay/android-developer/answer/9799150)
- [OpenFreeMap — tiles vetoriais grátis](https://openfreemap.org/)
- [Traccar — servidor de rastreamento open source](https://www.traccar.org/)
- [Supabase Realtime — preços](https://supabase.com/docs/guides/realtime/pricing)
- [OSRM — documentação](https://project-osrm.org/docs/v5.24.0/api/)
- [ANPD — LGPD](https://www.gov.br/anpd/)
