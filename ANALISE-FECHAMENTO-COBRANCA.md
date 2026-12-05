# Análise: fechamento do dia e cobrança sem devolver complexidade ao motorista

**Data:** 04/12/2026  
**Tipo:** análise de produto, dados e operação (sem implementação)  
**Complementos:** [ANALISE-SISTEMA-WEB.md](ANALISE-SISTEMA-WEB.md) — arquitetura e tempo real; [ANALISE-SIMPLICIDADE-MOTORISTA.md](ANALISE-SIMPLICIDADE-MOTORISTA.md) — UX simples; [ANALISE-OPERACAO-CAIXAS-TELAS.md](ANALISE-OPERACAO-CAIXAS-TELAS.md) — caixas, telas e nota fiscal.

---

## Premissas

- O motorista continua com o app simples: **não digita resumo, preço, total nem dados de cobrança**.
- O gestor precisa, no fim do dia, de **dados por parada** suficientes para acompanhar e cobrar cada cliente.
- A operação tem dois tipos de cliente: os que pagam **na entrega** (dinheiro/PIX) e os que pagam **depois** (boleto/fatura/periodicidade).
- O resumo do dia é **calculado pelo servidor**, não escrito pelo motorista.
- O piloto pode começar sem emissão de NF-e; isso é uma integração separada.

---

## 1. Resumo executivo

Sim, é possível manter o motorista simples **e** receber tudo o que o gestor precisa para cobrar. A regra é:

> **O motorista confirma; o servidor resume; o gestor cobra.**

Na prática:

1. **O app envia eventos por parada**, automaticamente, não um resumo digitado. Cada "Entreguei tudo", "Faltou item" ou "Recebi" vira um evento com cliente, horário, quantidades, forma de pagamento e posição; o servidor confirma cada um (ACK) e reenviar não duplica (idempotência).
2. **O servidor expande o evento** usando o pedido e a tabela de preços, calcula o valor, cria a conta a receber (ou o pagamento) e monta o resumo do dia.
3. **O motorista não tem um botão "Enviar resumo"** no meio do caminho. No fim do dia ele toca em **Terminei**; o app faz a conferência final, envia o que falta e mostra **"Tudo enviado"**. Se estiver sem internet, mostra **"Salvo no celular; enviamos quando houver internet"**.
4. **O gestor cobra no painel web**: vê o fechamento por motorista e por cliente, gera extrato/PDF/WhatsApp, registra pagamentos e acompanha o que está em aberto.

O ponto mais importante: **não peça ao motorista para "mandar o resumo" como tarefa separada**. Isso vira esquecimento, duplicidade e retrabalho. O envio tem de ser consequência dos toques; o fechamento é só a confirmação final.

---

## 2. O princípio: quem faz o quê

| Etapa | Motorista | Servidor | Gestor |
|---|---|---|---|
| Cadastro de cliente, preço e condição de pagamento | — | Guarda e versiona | Define |
| Rota do dia | Recebe pronta | Atribui e sincroniza | Monta e publica |
| Entrega | Toca **Entreguei tudo** ou **Teve problema** | Expande pedido, calcula, grava | Acompanha |
| Recebimento | Toca **Recebi / Não recebi** (só quando há cobrança na entrega) | Registra pagamento e caixa | Confere |
| Fechamento | Toca **Terminei** | Confere pendências, gera resumo | Revisa e fecha |
| Cobrança | — | Gera conta a receber/extrato | Envia, baixa e acompanha |
| Relatório | Vê só o resumo simples | Gera CSV/PDF | Usa e exporta |

**Regra de ouro:** o motorista só informa o que **só ele sabe** — o que entregou, o que recolheu, o que recebeu e o que deu errado. Preço, total, saldo, boleto e cobrança são do sistema e do gestor.

---

## 3. O que o gestor precisa por parada

| Dado | Por que | Quem fornece | Como |
|---|---|---|---|
| Cliente | Cobrança e histórico | Cadastro | ID do cliente na parada |
| Motorista / turno | Responsável e acerto | Servidor | `driver_id`, `shift_id` |
| Data e hora | Competência e comprovação | App + servidor | Evento com `occurred_at` e `received_at` |
| Situação | Entregue, parcial, fechado, não realizada | Motorista | Botão **Entreguei tudo** / **Teve problema** |
| Itens e quantidades entregues | Base do valor | Pedido + exceção do motorista | "Entreguei tudo" expande o pedido; "Faltou item" registra **qual item, quanto e o motivo**, e cria **reposição** |
| Recolhimento de embalagens | Estorno ou custódia | Motorista | **Sim/não** se recolheu; sem contagem; saldo estimado |
| Preço unitário | Valor da cobrança | Gestor/servidor | Tabela de preço por cliente/produto, com vigência |
| Valor da nota, desconto e total final | Cobrança | Servidor | Nota original; desconto por item faltante; total final |
| Forma de pagamento | Dinheiro no ato da conferência, PIX, boleto, fatura | Cadastro + exceção | Condição do cliente; "Outra forma" quando mudar |
| Valor recebido | Acerto de caixa | Motorista | **Recebi** sobre o **total final**; "outro valor" só na exceção |
| Nota fiscal / comprovante | Conferência e cobrança | Motorista/gestor | Nota **por cliente** vai na caixa; cliente confere; total e faltas **na hora**; desconto na hora |
| Observação | Contexto de disputa | Motorista | Etiqueta ou áudio, opcional |
| Posição | Comprovação de entrega | App | Automática |
| Status de sincronização | Confiança do dado | Servidor | ACK por evento; "pendente" visível |

**O que o motorista não precisa fornecer/calcular:** preço unitário, desconto, saldo do cliente, número da cobrança, dados bancários, CNPJ, condição de pagamento. Ele só vê o **total da nota e o total final** quando precisa receber.

---

## 4. O que o motorista faz (e o que ele não faz)

### Faz

- Abre a rota do dia e toca em **Começar**.
- Em cada parada: **Entreguei tudo** ou **Teve problema**.
- Se houver cobrança na entrega: **Recebi** ou **Não recebi**.
- No fim: **Terminei**.
- Se algo estiver faltando: responde a **uma** pergunta curta de conferência.

### Não faz

- Não digita resumo.
- Não calcula preço.
- Não escolhe forma de pagamento toda vez (vem do cadastro).
- Não vê a tabela de preços; vê apenas o valor a receber quando o cliente paga na entrega.
- Não vê saldo, extrato nem a cobrança do cliente (boleto/fatura).
- Não gera PDF nem manda cobrança.
- Não precisa entender o que é "sincronizar", "faturamento" ou "conta a receber".

### O caso da cobrança na entrega

Para o cliente que paga dinheiro/PIX na hora, o app mostra o valor a receber:

```
Receber R$ 48,00
[ RECEBI ]   [ NÃO RECEBI ]
```

O valor vem do pedido × preço cadastrado. O motorista não calcula. Se recebeu valor diferente (arredondamento, desconto autorizado), "Outro valor" fica como exceção; o gestor revisa.

Para o cliente que paga depois (boleto/fatura), **essa tela não aparece**. O motorista só entrega; o servidor cria a conta a receber e o gestor cobra.

---

## 5. O fechamento no app: a única ação de "enviar"

O motorista não tem um botão "Enviar resumo". Ele tem **Terminei**, que faz três coisas: confere, envia e mostra o resultado.

```
┌──────────────────────────────┐
│ Terminar o dia?              │
│ 18 entregues • 2 pendentes   │
│ R$ 312,00 em dinheiro        │
│                              │
│  ┌────────────────────────┐  │
│  │      TERMINEI          │  │
│  └────────────────────────┘  │
│  ┌────────────────────────┐  │
│  │  AINDA TENHO PARADA    │  │
│  └────────────────────────┘  │
└──────────────────────────────┘
```

Ao tocar em **Terminei**, o app:

1. **Confere** se cada parada tem situação e quantidades.
2. **Pergunta só o que falta** e só o que o motorista pode resolver:
   - "2 paradas sem pagamento informado. [Informar agora] [Deixar para o gestor]"
   - "Você recebeu R$ 312 em dinheiro? [Sim] [Não]"
3. **Envia** os eventos pendentes.
4. Mostra um de três estados:
   - **"Tudo enviado"** — todos os eventos com ACK do servidor.
   - **"Enviando…"** — ainda em andamento; pode fechar a tela.
   - **"Sem internet — salvo no celular. Enviamos quando voltar."** — o gestor vê "sync pendente".

**Se o motorista fechar com pendências**, o app não bloqueia. O gestor vê a lista "a conferir" e resolve. Simplicidade não pode virar dado perdido, mas também não pode virar refém do motorista.

**Se o motorista esquecer de fechar**, o gestor pode fechar pelo painel; o app avisa na próxima abertura ("O dia anterior está aberto. Fechar?"). O resumo continua disponível.

### E se o gestor quiser um PDF/WhatsApp do resumo?

Quem gera é a **web**, não o motorista. O gestor pode:

- abrir o fechamento do dia e baixar PDF/CSV;
- gerar o extrato do cliente e enviar por WhatsApp;
- compartilhar um link somente-leitura.

Se o dono também dirige e quiser compartilhar o resumo pelo celular, existe um **"Compartilhar resumo"** secundário no modo gestor — nunca no caminho do motorista.

---

## 6. O que o servidor faz com cada toque

### Evento mínimo

```json
{
  "eventId": "018f4c2e-...",
  "type": "delivery.confirmed",
  "shiftId": "shift_123",
  "stopId": "stop_456",
  "clientId": "client_789",
  "occurredAt": "2026-12-04T18:21:35Z",
  "outcome": "delivered",
  "items": [
    { "productId": "tela25", "qty": 4, "source": "order" },
    { "productId": "caixa", "qty": 2, "source": "order" }
  ],
  "returns": [],
  "note": "",
  "location": { "lat": -23.6671, "lon": -46.4612, "accuracy": 8.5 },
  "deviceId": "device_abc"
}
```

### Processamento

1. **Valida** cliente, parada, turno, duplicidade (`eventId`) e horário.
2. **Expande** `source: order` a partir do pedido do dia; `source: exception` vem do ajuste do motorista.
3. **Aplica preço** vigente na data da entrega, por cliente/produto; grava uma **fotografia (snapshot)** de `unit_price_cents` (mudança futura de preço não reescreve o passado).
4. **Calcula** `total_cents` e `billing_status`:
   - `paid` — recebido na entrega;
   - `pending_payment` — a receber;
   - `pending_price` — falta preço; não bloqueia a entrega;
   - `not_billable` — brinde, cortesia, devolução total.
5. **Cria** a entrega, a conta a receber ou o pagamento, e o movimento de caixa (se dinheiro).
6. **Atualiza** o resumo do dia e as pendências.
7. **Responde ACK** com o ID aceito; o app marca como sincronizado.
8. **Audita** o evento; correções são novos eventos, não edições silenciosas.

### Resumo do dia (servidor)

- Por motorista: paradas, entregues, parciais, fechadas, não realizadas, dinheiro esperado/contado, PIX/boleto, embalagens, pendências.
- Por cliente: entregas, valores, pagamentos, saldo, vencimento.
- Por rota: progresso, atrasos, exceções.
- Exportação CSV/PDF; link para o financeiro.

Exemplo de resposta do resumo:

```json
{
  "date": "2026-12-04",
  "driver": "João",
  "stops": 18,
  "delivered": 16,
  "pending": 2,
  "cashExpectedCents": 31200,
  "cashCountedCents": 31000,
  "receivablesOpenCents": 124000,
  "exceptions": [
    { "type": "payment_pending", "stopId": "stop_456" },
    { "type": "price_pending", "clientId": "client_789" }
  ]
}
```

---

## 7. Fechamento e cobrança no painel do gestor

### Tela de fechamento do dia

| Bloco | Conteúdo |
|---|---|
| Motorista | Início/fim, paradas, entregues, pendentes, última sincronização |
| Dinheiro | Esperado, contado, divergência, depósito |
| PIX/boleto | Valores recebidos e a receber |
| Embalagens | Deixadas, recolhidas, em custódia |
| Exceções | Preço pendente, pagamento não informado, entrega parcial, nota faltando |
| Ações | Revisar, ajustar preço, marcar pago, gerar cobrança, fechar o dia |

Ao **fechar o dia**, os valores ficam travados. Correção posterior é um **ajuste com motivo**, não uma edição que apaga o histórico. Reabrir exige permissão e fica auditado.

### Tela de contas a receber

| Campo | Exemplo |
|---|---|
| Cliente | Padaria Central |
| Período | 01–07/12 |
| Entregue | R$ 1.240,00 |
| Recebido | R$ 800,00 |
| Saldo | R$ 440,00 |
| Vencimento | 10/12 |
| Situação | Em aberto / Vencido / Pago / Parcial |
| Ações | Extrato, cobrança, WhatsApp, marcar pago, acordo |

### Tela do cliente

- Extrato do período: cada entrega, itens, valor, pagamento e saldo.
- Botão **Gerar extrato** (PDF) e **Enviar por WhatsApp**.
- Botão **Gerar cobrança** (PIX/boleto) quando a integração existir; no MVP, chave PIX/copy-paste e boleto anexado.
- Histórico de pagamentos e acordos.
- **Nunca** mostrar saldo do cliente para o motorista.

### Preço e condição de pagamento

- Preço por cliente e por produto (ou por embalagem, conforme a unidade que o cliente paga).
- Vigência (data de início/fim); o preço da entrega é o da data.
- Condição: dinheiro, PIX na entrega, boleto/fatura com prazo, ou misto.
- Histórico de alterações; quem mudou, quando e por quê.

### Conciliação

- No MVP: o gestor marca pago manualmente e anexa comprovante.
- Depois: importação de extrato PIX/boleto, conciliação automática por valor/CNPJ e fila de divergências.

---

## 8. Modelos de cobrança

| Modelo | Quando cobra | O que o motorista faz | O que o gestor faz |
|---|---|---|---|
| **Dinheiro na entrega** | Na parada | **Recebi** / **Não recebi** | Confere o caixa e deposita |
| **PIX na entrega** | Na parada | **Recebi** (PIX) | Confere o extrato |
| **Boleto/fatura** | No fechamento do período | Nada | Gera extrato/cobrança, envia, baixa |
| **Misto** | Depende do cliente | Só nos clientes de cobrança na entrega | Configura por cliente e concilia |

**Recomendação:** a condição de pagamento é **por cliente**, não por parada. O motorista só vê cobrança quando o cliente é "na entrega". Isso elimina a pergunta de forma de pagamento em toda parada.

### Cobrança ≠ nota fiscal

- O app atual registra "nota fiscal deixada" e confere itens da nota; isso é **comprovação de entrega/conferência**, não emissão de NF-e.
- Emitir NF-e/NFC-e é integração com provedor fiscal (Focus NFe, eNotas, Nuvem Fiscal, SEFAZ/prefeitura) e responsabilidade contábil. Não prometa emissão fiscal no MVP.
- O sistema pode guardar número, foto e valor da nota para o financeiro; a emissão fica para a fase 3, com contador.

### Conferência da nota e itens faltantes

- A nota é de **papel, por cliente/entrega**, e vai **dentro da caixa**; o cliente confere visualmente.
- **Não há XML e não há modelo por cliente**: o motorista **digita o total do papel** e toca **Conferir**.
- Se faltou, toca **Faltou item** e marca **qual item, quantas unidades e o motivo**.
- O gestor vê o motivo e pode **incluir a reposição na próxima entrega**; isso explica por que o valor veio diferente da nota.
- O app calcula o **desconto** e o **total final**; a cobrança usa o total final, não o total cheio.
- Se o cliente paga em dinheiro no ato, **Recebi** registra o total final; se é faturado, o total final vira conta a receber.
- Se a nota já foi emitida pelo valor cheio, o gestor emite **crédito/correção**; o app guarda o desconto e o motivo.
- Como a nota vai na caixa, o normal é ela **já ter sido emitida**; o desconto na hora exige tratamento fiscal (crédito/correção) pelo gestor/contador.
- Nota faltando ou cancelada não bloqueia a entrega; fica pendente para o gestor.
- Detalhes (nota, desconto, itens faltantes, reposição, regras): [ANALISE-OPERACAO-CAIXAS-TELAS.md](ANALISE-OPERACAO-CAIXAS-TELAS.md), seção 7.

### Reposição na próxima entrega

- Cada item faltante cria uma pendência: produto, quantidade, motivo e data.
- O gestor pode **incluir na próxima ordem**, marcar como **creditado** (desconto já aplicado) ou cancelar.
- A reposição explica a diferença da nota e fecha o ciclo de correção com o cliente.
- O motorista não gerencia a fila; ele só registra a falta na entrega.

### Desconto na hora

- `desconto = valor informado ou Σ (missing_qty × unit_price_cents)` quando o preço é conhecido.
- `total_final = total_nota − desconto − desconto_extra`.
- O app mostra **total da nota**, **desconto** e **total final**; o motorista não calcula.
- Desconto extra/arredondamento é exceção com motivo; o gestor vê e aprova se necessário.
- Se o cliente paga menos que o final, registra o valor real e a diferença; o gestor revisa.
- Se a nota foi emitida pelo total, o crédito/correção é do gestor; se é emitida depois, o final já sai certo.

### Cobrança sem integração (MVP)

- Extrato em PDF com logo, período, entregas e saldo.
- Texto pronto no WhatsApp com chave PIX e valor.
- Boleto anexado manualmente (arquivo/PDF) quando o banco fornecer.
- Marcar pago com data, valor e comprovante.

### Cobrança com integração (fase 2)

- PIX/boleto via Asaas, Efí, Mercado Pago ou similar.
- Webhook (aviso automático) de pagamento; baixa automática; conciliação.
- Lembretes de vencimento; régua de cobrança.
- Taxas por transação e contratos precisam entrar na conta.

---

## 9. Modelo de dados

### O que o app atual já tem — e o que falta

| Hoje | Limite para cobrança |
|---|---|
| `stops.payment_method`, `stops.paid_at` | Registra **como** e **se** pagou, mas o pagamento não guarda **quanto**; o valor só aparece se houver nota conferida (`invoice_items`) |
| `invoices` / `invoice_items` com `qty`, `unit_cents`, `delivered` | Serve de base, mas não é uma conta a receber nem tem vigência de preço |
| `route_clients` com caixa/tela25/tela30 | Pedido por embalagem; falta preço e unidade de cobrança |
| `clients` com nome/endereço | Falta CNPJ, condição de pagamento, limite e dados de cobrança |
| PDFs locais | Relatórios, não títulos financeiros |

### Tabelas novas (ou equivalentes)

| Tabela | Papel |
|---|---|
| `products` | Produto/serviço, unidade (caixa, tela25, tela30), conversão para carga |
| `price_lists` / `client_prices` | Preço por cliente/produto, vigência, histórico |
| `orders` / `order_items` | Pedido do dia por cliente |
| `deliveries` / `delivery_items` | Entrega real, com snapshot de preço |
| `receivables` | Conta a receber por cliente/período/entrega |
| `payments` | Pagamento recebido (dinheiro/PIX/boleto), com motorista/turno |
| `payment_allocations` | Quanto de cada pagamento abate cada conta |
| `statements` | Extrato do cliente no período |
| `cash_sessions` | Caixa esperado/contado por turno |
| `packaging_movements` | Custódia de embalagens (não é cobrança, mas afeta o acerto) |
| `invoices` / `invoice_missing_items` | Nota, faltantes, desconto, total final, cash e fila de reposição |
| `invoice_conferences` | Quem conferiu, quando, com foto/assinatura (evento) |
| `audit_log` | Quem mudou preço, baixou pagamento, fechou o dia |

### Exemplo de entrega e conta a receber

```sql
create table deliveries (
  id uuid primary key,
  company_id uuid not null,
  client_id uuid not null,
  driver_id uuid not null,
  shift_id uuid not null,
  delivery_event_id uuid not null,   -- idempotência
  occurred_at timestamptz not null,
  status text not null,              -- delivered, partial, failed, closed
  billing_status text not null,      -- paid, pending_payment, pending_price, not_billable
  original_total_cents bigint not null default 0,
  discount_cents bigint not null default 0,
  final_total_cents bigint not null default 0,
  cash_received_cents bigint not null default 0,
  note text not null default '',
  unique (delivery_event_id)
);

create table delivery_items (
  id uuid primary key,
  delivery_id uuid not null references deliveries(id),
  product_id uuid not null,
  ordered_qty numeric(12,3) not null,
  delivered_qty numeric(12,3) not null,
  missing_qty numeric(12,3) not null default 0,
  missing_reason text,               -- estoque, avaria, cliente recusou
  unit_price_cents bigint,           -- snapshot; null = preço pendente
  source text not null               -- order, exception
);

create table receivables (
  id uuid primary key,
  company_id uuid not null,
  client_id uuid not null,
  delivery_id uuid,
  amount_cents bigint not null,
  due_date date,
  status text not null,              -- open, paid, partial, overdue, canceled
  created_at timestamptz not null default now()
);

create table payments (
  id uuid primary key,
  company_id uuid not null,
  client_id uuid not null,
  driver_id uuid,
  shift_id uuid,
  amount_cents bigint not null,
  method text not null,              -- cash, pix, boleto, transfer
  received_at timestamptz not null,
  reference text,
  created_at timestamptz not null default now()
);
```

### Preço: a decisão que evita retrabalho

- Defina **por que unidade o cliente paga**: pão, caixa, tela de 25, tela de 30 ou produto.
- A massa é cobrada **por tela** (25/30), não por pão. A conversão 25/30 pães por tela serve para **carga e produção**, não para a conta.
- O preço é uma **fotografia (snapshot)** no momento da entrega; mudança futura não altera o passado.
- Sem preço, a entrega é registrada com `pending_price`; o gestor resolve na fila. **O motorista nunca é bloqueado por falta de preço.**

---

## 10. Regras e exceções

| Situação | O que o motorista faz | O que o servidor faz | O que o gestor vê |
|---|---|---|---|
| Entrega completa | **Entreguei tudo** | Expande pedido, calcula, cria recebível/pagamento | Entrega e valor |
| Faltou produto | **Faltou item** | Grava `missing_qty` por item; calcula desconto e total final | Item, desconto, total final |
| Nota divergente | **Conferir / Faltou item** | Marca divergência; não cobra o total cheio | Correção/crédito |
| Desconto na hora | **Faltou item → confirmar** | Calcula `desconto` e `final`; registra motivo | Total original, desconto, final |
| Reposição | **Faltou item** | Cria pendência de reposição | Motivo e "repor na próxima" |
| Nota emitida pelo total | — | Mantém original e final; sinaliza crédito | Crédito/correção fiscal |
| Nota faltando | **Sem nota / foto** | Entrega registrada; nota pendente | Fila de notas a conferir |
| Cliente recusou | **Teve problema → Não deu** + observação | Não cobra; registra motivo | Não realizada, motivo |
| Estava fechado | **Teve problema → Estava fechado** | Não cobra; agenda retorno | Pendente/retorno |
| Recolheu as vazias? | **Sim/Não** | Estima custódia (esperado ou 0); não altera a venda | Embalagens: sim/não; saldo estimado |
| Preço ausente | Nada (não vê preço) | Grava `pending_price`; não gera cobrança | Fila "preço pendente" |
| Pagamento não informado | Nada, ou "Deixar para o gestor" no fechamento | Grava `pending_payment` | Fila "pagamento a conferir" |
| Dinheiro não recebido | **Não recebi** | Cria conta a receber | Cobrança a fazer |
| Reenvio do mesmo evento | Nada | Deduplica por `eventId` | Nenhuma duplicidade |
| Celular perdido antes do sync | Nada | Último ACK conhecido | Lacuna explícita; lançar manualmente com auditoria |
| Preço mudou no meio do dia | Nada | Usa o preço da data da entrega | Histórico de vigência |
| Desconto/arredondamento | "Outro valor" (exceção) | Registra valor recebido e diferença | Aprova ou ajusta |
| Pagamento parcial | Nada | Aloca parte e deixa saldo | Saldo em aberto |
| Cliente atrasado | Nada | Aging (lista por atraso) | Régua de cobrança |
| Troca de motorista no dia | Nada | Fecha/abre turno, transfere custódia | Acerto por turno |

**Regra:** o motorista nunca fica bloqueado por dado financeiro que não é dele. O sistema registra a pendência e o gestor resolve.

---

## 11. Completude, sincronização e confiança

### Garantias

1. **Todo evento tem ID e ACK.** O app só mostra "Tudo enviado" quando o servidor confirmou todos.
2. **Nada é enviado uma vez só.** Retry com backoff; idempotência no servidor.
3. **O fechamento faz uma varredura.** O app pergunta apenas o que o motorista pode responder.
4. **O gestor vê o que falta.** "Sync pendente", "preço pendente", "pagamento a conferir" são filas visíveis, não erros silenciosos.
5. **Cobrança só nasce de evento confirmado.** Evento não sincronizado não vira conta a receber; fica pendente até o ACK.
6. **Correção é evento novo.** Não se apaga pagamento ou entrega; ajusta-se com motivo e auditoria.

### O que o resumo do dia contém

- **Para o motorista:** "18 entregues, 2 pendentes, R$ 312 em dinheiro, tudo enviado." Sem preço, sem saldo, sem cobrança.
- **Para o gestor:** o detalhamento por parada e por cliente, com valores, pagamentos, pendências e ações.
- **Para o financeiro:** CSV/PDF com entregas, valores, recebimentos e saldos.

### Métricas de completude

| Métrica | Meta |
|---|---|
| Paradas com evento ACKed até o fim do dia | 100% (ou pendência explícita) |
| Entregas com preço definido | > 98% |
| Divergência de caixa (sobre o total final) | < 1% |
| Desconto na hora sem erro de cálculo | > 98% |
| Notas emitidas com crédito pendente | < 2% |
| Faltas com motivo registrado | 100% |
| Reposições resolvidas | > 90% |
| Fechamento do motorista sem ajuda | > 90% |
| Tempo do gestor para fechar um motorista | < 5 min |
| Cobranças geradas em 24 h | > 90% |
| Notas conferidas | > 95% |
| Itens faltantes registrados por item | 100% |
| Divergências de nota resolvidas | < 2% |
| Duplicidade de cobrança | 0 |
| Tempo médio de recebimento | Medir e reduzir |

---

## 12. Segurança, auditoria e LGPD

- **Papéis:** motorista vê o próprio turno e o próprio caixa; gestor vê a operação e o financeiro; financeiro vê contas a receber; ninguém vê tudo por padrão.
- **Auditoria:** quem alterou preço, quem baixou pagamento, quem fechou/reabriu o dia, quem exportou.
- **Imutabilidade:** entregas e pagamentos são eventos; correções são ajustes com motivo.
- **Fechamento:** dia fechado não é editado; reabertura exige permissão e registro.
- **LGPD:** dados financeiros e de clientes são pessoais; acesso mínimo, retenção definida, criptografia, backups e resposta a incidente.
- **Fiscal:** emissão de NF-e é integração separada, com contador; o sistema não substitui o software fiscal.
- **Cobrança:** práticas de cobrança (juros, multa, protesto, negativação) têm regras jurídicas; valide com contador/advogado antes de automatizar.

---

## 13. Escopo do MVP e fases

### Fase 1 — piloto (o suficiente para cobrar)

- Eventos por parada com ACK e idempotência.
- Pedido + tabela de preço + snapshot.
- Nota por cliente/entrega, total digitado do papel, faltas com motivo e desconto/total final (sem XML, sem modelo).
- Fila de reposição para a próxima entrega.
- Resumo do dia no servidor.
- Fechamento do motorista (**Terminei**) e do gestor.
- Contas a receber manual.
- Extrato do cliente em PDF/WhatsApp.
- Marcar pago (total/parcial) com comprovante.
- Acerto de caixa do motorista.
- Exportação CSV/PDF.

**Não entra:** PIX/boleto integrado, régua automática, NF-e, portal do cliente.

### Fase 2 — cobrança integrada

- PIX/boleto via provedor; webhooks.
- Conciliação bancária; baixa automática.
- Régua de cobrança e lembretes.
- Descontos, juros, multa, acordos.
- OCR/IA da nota no backoffice, com revisão.
- Desconto extra com aprovação; crédito/correção de nota; múltiplas notas por cliente.
- Relatórios de aging e inadimplência.

### Fase 3 — fiscal e portal

- NF-e/NFC-e com provedor fiscal.
- Portal do cliente para extrato e segunda via.
- Previsão de recebimento e conciliação contábil.

### Ordem de construção

1. Contrato de evento + outbox + ACK.
2. Tabela de preço + snapshot + `pending_price`.
3. Resumo do dia + fechamento.
4. Contas a receber + extrato + marcar pago.
5. Acerto de caixa.
6. Integrações de cobrança.
7. Fiscal.

---

## 14. Riscos e mitigação

| Risco | Mitigação |
|---|---|
| Motorista esquece de confirmar pagamento | Fechamento pergunta só o que falta; "deixar para o gestor" é permitido |
| Preço errado ou ausente | Fila de preço pendente; snapshot; revisão no fechamento |
| Cobrança em duplicidade | Idempotência por `eventId`; uma conta por entrega |
| Dados perdidos offline | Fila local, retry, ACK, sync frequente, aparelho reserva |
| Divergência de caixa | Esperado × contado; comprovante; auditoria |
| Cliente disputa valor | Evidência: evento, horário, posição, foto da nota, assinatura quando houver |
| Gestor vira gargalo | Rotina diária de fechamento; filas; delegação |
| Erro fiscal | Não emitir NF-e no MVP; integrar com contador/provedor |
| Vazamento de dados financeiros | RBAC, auditoria, criptografia, acesso mínimo |
| Cobrança abusiva | Validar juros/multa/protesto com jurídico; comunicação clara |
| Taxas de PIX/boleto | Comparar provedores; repassar ou absorver com consciência |
| Complexidade voltar | Revisão: "isso é do motorista, do gestor ou do financeiro?" |

---

## 15. O que não fazer

- **Não** pedir ao motorista para digitar resumo, preço ou valor.
- **Não** criar um botão "Enviar resumo" como mecanismo principal; o envio é automático e **Terminei** é a confirmação.
- **Não** bloquear a entrega porque falta preço.
- **Não** gerar cobrança a partir de evento não confirmado.
- **Não** cobrar duas vezes no reenvio.
- **Não** deixar o motorista ver saldo/conta a receber do cliente.
- **Não** editar dia fechado sem auditoria.
- **Não** confundir "nota fiscal deixada" com NF-e emitida.
- **Não** cobrar item faltante.
- **Não** cobrar o total cheio quando há desconto.
- **Não** pedir ao motorista para calcular desconto.
- **Não** deixar o motorista editar preço unitário.
- **Não** ignorar o crédito/correção quando a nota já foi emitida.
- **Não** confirmar nota divergente no automático.
- **Não** pedir ao motorista para digitar item, preço ou imposto.
- **Não** cobrar automaticamente de OCR/IA sem revisão.
- **Não** construir um ERP financeiro completo antes do piloto.
- **Não** usar planilha paralela como verdade depois do piloto.

---

## 16. Próximos passos

1. **Workshop com o gestor (1 dia):** definir por cliente a condição de pagamento (dinheiro, PIX, boleto, fatura) e a unidade de preço (pão, caixa, tela).
2. **Fechar o contrato do evento** e o checklist de fechamento do motorista (2–3 dias).
3. **Prototipar as telas do gestor**: fechamento do dia, contas a receber, extrato do cliente.
4. **Piloto em uma rota (2 semanas):** comparar o resumo do sistema com a planilha manual; medir preço pendente, divergência de caixa e tempo de fechamento.
5. **Só depois** integrar PIX/boleto e NF-e.

Se quiser, o próximo artefato pode ser o **contrato de eventos + checklist de fechamento** ou o **protótipo das telas de fechamento e cobrança** do gestor. O primeiro resolve a base de dados; o segundo mostra, na prática, como o gestor cobra sem pedir nada extra ao motorista.
