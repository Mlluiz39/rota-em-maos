# Análise: caixas, telas de 25/30 e recolhimento — as duas rotas

**Data:** 04/12/2026  
**Tipo:** análise de domínio, dados e UX (sem implementação)  
**Complementos:** [ANALISE-SISTEMA-WEB.md](ANALISE-SISTEMA-WEB.md) — arquitetura e tempo real; [ANALISE-SIMPLICIDADE-MOTORISTA.md](ANALISE-SIMPLICIDADE-MOTORISTA.md) — UX simples; [ANALISE-FECHAMENTO-COBRANCA.md](ANALISE-FECHAMENTO-COBRANCA.md) — resumo do dia e cobrança.

---

## Premissas

- **Rota de confeitaria**: o motorista leva confeitaria em **caixas**; a **nota com itens e valores vai dentro da caixa**; em alguns clientes ela é conferida na hora e o pagamento é **em dinheiro no ato da conferência**; precisa informar quantas caixas entregou e quantas caixas vazias recolheu.
- **Rota de massas**: o motorista leva massas em **telas de 25 pães** e **telas de 30 pães**; a massa é cobrada **por tela** (25/30), não por pão; recolhe essas telas vazias e, em alguns clientes, também **caixas**.
- "Recolher" aqui significa **retirar embalagem vazia** (caixa/tela), não devolver produto vendido.
- **Não há XML**: a nota é **por cliente/entrega**, de papel, e a conferência é **visual com o cliente**.
- Quando falta item, o **desconto é feito na hora**, sobre o valor da nota; o motorista precisa ver o **valor final a receber**.
- O motorista não deve contar tudo em toda parada: ele confirma o caso normal e ajusta a exceção.
- O gestor precisa dos números exatos para **custódia de embalagens**, **acerto de dinheiro**, **conferência da nota**, **desconto aplicado** e **cobrança**.

---

## 1. Resumo executivo

A operação tem **duas famílias de rota** e **três tipos de embalagem** (caixa, tela de 25, tela de 30). O erro mais caro seria tratar "caixa" como uma coisa só: ela pode ser **produto vendido** e **embalagem retornável** ao mesmo tempo.

A regra que resolve:

> **O motorista confere a nota, ajusta o que faltou, aplica o desconto na hora e recebe; o servidor registra o valor final; o gestor vê produto, embalagem, nota e dinheiro separados.**

Na prática:

- Na rota de confeitaria, a tela mostra **caixas** — nunca telas de 25/30.
- Na rota de massas, mostra **telas de 25 e 30** e, só quando fizer sentido, **caixas**.
- A nota vai **dentro da caixa**; o cliente confere os itens e valores na hora.
- O caso comum é: **Conferir e receber** → **Recebi** (se o cliente paga em dinheiro).
- Se faltou item, o app mostra **qual item e quanto**, calcula o **desconto** e o **total final**; o motorista não faz conta.
- Se o cliente paga em dinheiro, aparece **Recebi R$ final / Não recebi**; se paga depois, o valor final fica como conta a receber.
- O gestor recebe: produto entregue, embalagem deixada/recolhida/saldo por cliente, **nota original, desconto, valor final**, dinheiro esperado/contado e valor a cobrar.

O app atual já tem a base certa: `caixa`, `tela25` e `tela30` são tipos separados, o ledger de `movements` registra deixado/recolhido/carregado/conferido/ajuste e o saldo é calculado, nunca editado. A conferência de nota já existe em `invoices`/`invoice_items`, com itens, valores unitários e quantidades entregues. O que falta é **separar produto de embalagem na venda**, **registrar item faltante de forma estruturada**, **calcular desconto e valor final na hora**, **guardar o valor recebido** e **configurar por rota/cliente**.

---

## 2. O mapa da operação

| Rota | Produto vendido | Embalagem que sai | Embalagem que volta | Nota fiscal | Pagamento típico |
|---|---|---|---|---|---|
| **Confeitaria** | Caixa de confeitaria | Caixa | Caixa vazia | Vai **dentro da caixa**; conferência **visual** com o cliente | **Dinheiro no ato da conferência** em alguns; outros faturado |
| **Massas** | Tela de 25 / tela de 30 | Tela 25, tela 30 | Tela 25/30 vazia; às vezes caixa | Nota **por cliente/entrega**; conferência **visual** | Faturado em muitos; dinheiro em alguns |
| **Mista** | Confeitaria + massas | Caixa + telas | Caixas e telas | Depende do cliente | Depende do cliente |

### A ambiguidade que precisa ser resolvida no modelo

"Caixa" pode significar três coisas:

1. **Produto**: "3 caixas de confeitaria" = 3 unidades vendidas.
2. **Embalagem**: "3 caixas vazias" = 3 recipientes retornáveis.
3. **Unidade de preço**: o cliente paga por caixa, não por doce.

O sistema precisa de campos distintos:

- `delivered_qty` — quanto produto foi entregue (caixas de confeitaria, telas de 25/30).
- `packaging_left_qty` — quantas embalagens ficaram no cliente.
- `packaging_collected_qty` — quantas embalagens vazias voltaram.
- `packaging_balance` — saldo estimado do cliente: abertura + deixadas − recolhidas (sim/não) + ajustes.

Na maioria dos casos, **1 produto = 1 embalagem** (1 caixa de confeitaria = 1 caixa; 1 tela de 25 = 1 tela). Mas o modelo deve permitir que sejam diferentes (uma caixa com vários itens, uma tela reaproveitada, etc.). O padrão é 1:1; a exceção é explícita.

---

## 3. Como ficam as duas rotas no sistema

### Configuração da rota

| Campo | Confeitaria | Massas |
|---|---|---|
| Tipo | `confeitaria` | `massas` |
| Embalagens habilitadas | `caixa` | `tela25`, `tela30` (+ `caixa` opcional) |
| Produtos | Confeitaria (por caixa) | Massas (por tela 25/30) |
| Preço | Por caixa | Por tela de 25 / tela de 30 |
| Nota fiscal | Por cliente; vai dentro da caixa; **preenchida na hora** | Por cliente; **preenchida na hora** |
| Pagamento padrão | Dinheiro no ato da conferência ou faturado, por cliente | Faturado ou dinheiro, por cliente |
| Desconto | Na hora, se faltar item | Na hora, se faltar item |
| Recolhimento padrão | **Sim/não** (sem contagem); saldo estimado | **Sim/não** (sem contagem); caixas quando houver |

**Regra de tela:** o app só mostra o tipo de embalagem que a rota/cliente realmente usa. Nada de seis contadores em toda parada.

### Cliente

- Pode ter um **pedido habitual** por produto (3 caixas de confeitaria; 4 telas de 25 + 2 de 30).
- Pode ter uma **política de recolhimento**: troca 1:1, recolher saldo, não recolhe.
- Pode ter **condição de pagamento**: dinheiro no ato da conferência, PIX na entrega, boleto/fatura.
- Pode ter **saldo de embalagem** conhecido; se não tiver, aparece "a conferir", não zero.

---

## 4. A tela da parada

### O princípio: o papel é a nota; o app registra total, faltas e motivo

- A nota é **por cliente/entrega** e vai dentro da caixa; **não há XML**.
- O cliente confere **visualmente** a nota de papel.
- O motorista digita o **total da nota** no teclado numérico e, se faltou item, marca **o item, a quantidade e o motivo**.
- **Não há modelo por cliente** e não há pré-preenchimento automático; o valor vem do papel.
- O app não reproduz a nota inteira: **total + faltas + motivo** bastam.

### Rota de confeitaria

```
┌──────────────────────────────┐
│ Padaria Central              │
│ Nota 1234                    │
│ Total da nota: R$ [ 120,00 ] │
│                              │
│ Faltou item?                 │
│ [Doces] [Salgados] [Outro]   │
│                              │
│ Recolheu as caixas vazias?   │
│ [ SIM ]        [ NÃO ]       │
│                              │
│  [ CONFERIR E RECEBER ]      │
└──────────────────────────────┘
```

- O total é **digitado do papel**; não vem de cadastro nem do último atendimento.
- **Faltou item?** mostra um catálogo curto; o motorista toca no item, informa a quantidade e o motivo.
- **Recolheu as caixas vazias?** é **sim/não**, sem contagem.
- **Conferir e receber** mostra o total final; se dinheiro, **Recebi/Não recebi**; se faturado, conta a receber.
- **Outro** para item fora do catálogo: nome curto/áudio + valor do desconto.
- Foto da nota é opcional; não é obrigatória.

### Rota de massas

```
┌──────────────────────────────┐
│ Padaria Central              │
│ Nota 5678                    │
│ Total da nota: R$ [  64,00 ] │
│                              │
│ Faltou item?                 │
│ [Tela 25] [Tela 30] [Outro]  │
│                              │
│ Recolheu as telas vazias?    │
│ [ SIM ]        [ NÃO ]       │
│                              │
│  [ CONFERIR E RECEBER ]      │
└──────────────────────────────┘
```

- A massa é cobrada **por tela**; o item faltante é a tela (25/30), não o pão.
- **Recolheu as telas vazias?** é **sim/não**; as telas são muitas, então o motorista **não conta uma a uma**.
- Se o cliente também devolve caixas, aparece um segundo **sim/não** para caixas; sem contagem.

### O que o app grava

| Campo | Exemplo |
|---|---|
| Nota | 1234 |
| Total do papel | R$ 120,00 |
| Faltou | 1 caixa de doces |
| Motivo | faltou no estoque |
| Desconto | R$ 40,00 |
| Total final | R$ 80,00 |
| Dinheiro recebido | R$ 80,00 |
| Conta a receber | R$ 80,00 |
| Recolheu vazias | Sim/Não (estimativa, sem contagem) |
| Repor na próxima | 1 caixa de doces (pendente) |
| Foto | opcional |

### Se faltou item: item, quantidade e motivo

- O app mostra um **catálogo curto** (doces, salgados, tela 25, tela 30, outro) — não é a nota inteira.
- O motorista toca no item, informa a **quantidade** e escolhe o **motivo**: faltou no estoque, avaria, cliente recusou, outro.
- O **motivo é obrigatório**; é o que o gestor usa para corrigir a próxima entrega.
- O desconto pode ser calculado pelo preço do catálogo ou digitado a partir do valor do papel; o app mostra o total final.
- Se o cliente recusou, a etiqueta é "cliente recusou"; não é falta de estoque.
- **"Outro item"**: nome curto/áudio + valor do desconto; o gestor completa.

### Desconto e total final

- `total_final = total_nota − desconto`.
- O app mostra **total da nota**, **desconto** e **final** em letras grandes; vire a tela para o cliente conferir.
- Se o cliente negociar extra/arredondamento, **"Ajustar valor"** com motivo; o gestor aprova.
- Se o cliente pagar menos, registra o valor real e a diferença.
- O motorista **não calcula de cabeça** e **não edita preço unitário**.

### Papel × app

- O papel é a nota que o cliente confere; o app é o registro/calculadora.
- Se o total do papel e o do app divergirem, **vale o papel**; o motorista pode sobrescrever o total com um motivo; o gestor revisa.
- A foto é opcional; o número da nota é o elo com o papel.

---

## 5. Recolhimento: sim ou não, sem contagem

### O que o motorista vê

- **"Recolheu as telas vazias? [Sim] [Não]"**
- **"Recolheu as caixas vazias? [Sim] [Não]"** — quando houver caixas na rota/cliente.
- Nenhum contador, nenhuma quantidade, nenhuma tela de "quantas".

### O que o sim/não significa

- **Sim** = recolheu as vazias que estavam no cliente (ou as entregues hoje, quando a troca é 1:1). O sistema assume a quantidade esperada.
- **Não** = não recolheu nenhuma.
- Se recolheu só parte, o caso é exceção: o motorista marca **Não** e avisa o gestor; a conferência ajusta. O caminho comum continua sendo sim/não.
- **Telas de pão são muitas**: a contagem não é tarefa do motorista. Quem conta é o gestor, no depósito ou numa conferência combinada.

### O trade-off: saldo estimado, não exato

Sem contagem, o saldo de embalagens deixa de ser exato:

```
saldo ≈ abertura + deixadas − (Sim ? esperado : 0) + ajustes
```

- `Sim` assume o esperado (entregue hoje + saldo conhecido); `Não` assume zero.
- O sistema marca o recolhimento como **estimado** (`exact=false`).
- O gestor corrige com uma **contagem** (`counted`) e um **ajuste** com motivo, quando precisar.
- Para o dia a dia, o sim/não basta para saber **quem não devolveu** e cobrar/lembrar na próxima.
- Para fechamento contábil/inventário, o gestor faz contagem periódica — não o motorista.

### Regras

- **Não bloquear** a entrega nem o recolhimento por saldo ou por quantidade.
- **Telas de 25 e 30** continuam separadas; caixas não viram pães.
- **Caixa em rota de massas** é opcional: só aparece se o cliente tem caixa/histórico ou se o gestor habilitou.
- Se o cliente devolve mais do que o esperado, o gestor ajusta na contagem; o motorista não precisa decidir.
- Se o cliente não devolveu, o gestor vê "Não recolheu" e pode lembrar na próxima entrega.

### Custódia no veículo (opcional)

- Também fica **estimada**; o depósito confere na saída/retorno.
- Se o gestor quiser precisão, faz a contagem no veículo; o motorista não conta tela por tela.

---

## 6. Dinheiro

### Cliente que confere e paga na hora

- A nota com itens e valores está **dentro da caixa**; o cliente confere.
- Se não falta nada, o app mostra **"Recebi R$ 120"** (total da nota).
- Se faltou item, o app mostra **"Recebi R$ 80"** (total final, já com o desconto).
- O motorista toca **Recebi** ou **Não recebi**.
- **Recebi** entra no caixa esperado do motorista; **Não recebi** vira conta a receber.
- O motorista vê o **total da nota** e o **total final**; não vê a tabela de preços.
- Se recebeu valor diferente (arredondamento/desconto extra), **"Outro valor"** é exceção; o gestor revisa.
- Se o cliente paga em espécie e precisa de troco, o app pode mostrar o troco; o caixa conta o valor líquido.

### Cliente faturado

- A tela de dinheiro **não aparece**.
- O **total final** (nota − desconto) vira conta a receber; o gestor cobra no web.
- Se o cliente pagar em dinheiro mesmo assim, o gestor registra o pagamento e ajusta a condição.

### Acerto do motorista

- `caixa_esperado` = soma dos **valores finais** recebidos em dinheiro no turno.
- `caixa_contado` = o que o motorista entrega ao gestor.
- `divergência` = contado − esperado.
- PIX/boleto não entram no caixa em espécie; entram como recebimento eletrônico.

---

## 7. Nota fiscal e conferência

### O que é — e o que não é

- **Nota que vai dentro da caixa**: é **por cliente/entrega**, tem itens e valores, e o cliente confere **visualmente** na entrega. Em alguns clientes, paga em dinheiro no ato.
- **NF-e/NFC-e**: documento fiscal emitido pela empresa; não é o app do motorista. Emissão é integração separada, com contador/provedor.
- **Conta a receber/boleto**: cobrança; não é nota fiscal.

### O fluxo real

1. A nota é preparada **por cliente/entrega** e vai **dentro da caixa**.
2. O cliente confere **visualmente** a nota de papel.
3. O motorista digita o **total da nota** no teclado numérico — o valor vem do papel, não de um cadastro/modelo.
4. Se faltou item, marca **qual item, quantas unidades e o motivo**.
5. O app calcula o **desconto** (ou recebe o valor do desconto) e o **total final**.
6. Se o cliente paga em dinheiro no ato, **Recebi** registra o total final; se é faturado, o total final vira conta a receber.
7. Foto da nota é opcional; o papel prevalece.
8. Se a nota já foi emitida pelo valor cheio, o gestor emite **crédito/correção**; se é emitida depois, o valor final já sai certo.

### Preenchimento na hora

```
Nota 1234
Total da nota: R$ [ 120,00 ]
Faltou item?
[Doces] [Salgados] [Outro]
[ CONFERIR E RECEBER ]
```

- O motorista digita o total do papel; **não existe modelo por cliente** nem preenchimento automático.
- **Faltou item?** mostra um **catálogo curto** (doces, salgados, tela 25, tela 30, outro); o motorista toca no item, informa a quantidade e o motivo.
- O desconto pode ser calculado pelo preço do catálogo ou digitado pelo motorista a partir do valor do papel; o app mostra o total final.
- **Não há XML** e o motorista **não digita a nota inteira**: total + faltas + motivo bastam.
- Se o cliente exige assinatura, aparece **Assinar** ou **Foto da nota assinada** — só quando configurado.

### Faltou item: item, quantidade e motivo

```
Faltou o quê?
[Doces] [Salgados] [Tela 25] [Tela 30] [Outro]
Quantidade: [−] 1 [+]
Motivo: [Faltou no estoque] [Avaria] [Cliente recusou] [Outro]
Desconto: R$ [ 40,00 ]
[ CONFIRMAR ]
```

- O **motivo é obrigatório**; é o que o gestor usa para corrigir a próxima entrega.
- O app grava `qty`, `reason` e `discount_cents` em `invoice_missing_items`.
- Se o item não estiver no catálogo, **"Outro"** permite nome curto/áudio + valor do desconto; o gestor completa.
- Se o cliente recusou, o motivo é a etiqueta "cliente recusou"; não é falta de estoque.

### Reposição para a próxima entrega

- Cada item faltante cria uma **reposição pendente** para o cliente: produto, quantidade, motivo e data.
- O gestor vê "repor 1 caixa de doces — faltou no estoque" e pode:
  - **incluir na próxima entrega** (vira item da próxima ordem);
  - marcar como **creditado** (desconto já aplicado, sem reposição);
  - cancelar, com motivo.
- Quando a reposição entra na próxima ordem, o motorista a vê como um item normal (opcionalmente com a etiqueta "reposição").
- Isso fecha o ciclo: o valor veio diferente da nota, o gestor sabe **por quê** e **o que repor**.

### Desconto na hora

- `desconto = valor informado ou Σ (qty × unit_price_cents)`.
- `total_final = total_nota − desconto − desconto_extra`.
- O app mostra **total da nota**, **desconto** e **total final** em letras grandes; vire a tela para o cliente conferir.
- O motorista **não calcula de cabeça** e **não edita preço unitário**.
- Desconto extra/arredondamento é exceção com motivo; o gestor vê e aprova se necessário.
- Se o cliente paga em dinheiro, **Recebi** usa o total final.
- Se o cliente paga menos que o final, registra o valor real e a diferença; o gestor vê.
- Se a nota já foi emitida pelo valor cheio, o gestor emite crédito/corrige; o app guarda o desconto e o motivo.
- **Atenção fiscal:** como a nota vai dentro da caixa, ela normalmente já foi emitida; o desconto na hora gera a necessidade de **crédito/correção fiscal**. O app registra o desconto; a correção é do gestor/contador.

### O que o gestor vê

- **Total do papel**, **desconto**, **total final**, **dinheiro recebido** e **conta a receber**.
- Status por nota: **a conferir, conferida, com desconto, paga, divergente, sem nota, cancelada**.
- Itens faltantes: produto, quantidade, motivo, valor do desconto e **reposição pendente**.
- Ações: conferir, corrigir, creditar, incluir reposição na próxima entrega, anexar foto, marcar sem nota.
- Vínculo com a entrega, a conta a receber e o extrato do cliente.

### Regras

- O motivo da falta é obrigatório; sem motivo, o gestor não consegue corrigir a próxima entrega.
- A conferência não altera preço unitário sozinha; divergência vai para o gestor.
- A cobrança usa o **total final** (nota − desconto), não o total cheio.
- Item faltante não é cobrado; ele gera **reposição** ou **crédito**.
- Se a nota já foi emitida para o total e faltou item, o gestor emite crédito/corrige; o motorista não faz isso.
- Nota faltando não bloqueia a entrega; a entrega é registrada e a nota fica pendente.
- Cliente que recusa assinatura: registra a recusa e segue; o gestor trata.
- Nota cancelada: não cobra; se já cobrou, estorna.
- Uma nota por cliente/entrega no MVP; várias exigem tabela de vínculo (fase 2).
- OCR/IA e foto são opcionais e ficam no backoffice; nunca cobrar automático de leitura de foto.
- **Não há XML** e **não há modelo por cliente**; o app preenche total/faltas/motivo na hora.
- Não mostrar preço unitário, imposto ou CFOP para o motorista; ele vê o total da nota e o final.

### Modelo de dados da nota

```sql
create table invoices (
  id uuid primary key,
  company_id uuid not null,
  client_id uuid not null,
  delivery_id uuid,
  number text,                                    -- opcional; pode vir do papel/foto
  series text,
  issued_at date,
  paper_total_cents bigint not null,               -- total do papel
  discount_cents bigint not null default 0,        -- itens faltantes
  manual_discount_cents bigint not null default 0, -- negociação/arredondamento
  final_total_cents bigint not null,
  payment_status text not null,                    -- paid, pending, not_billable
  cash_received_cents bigint not null default 0,
  status text not null,                            -- pending, conferred, discounted, paid, diverged, missing, canceled
  source text not null default 'manual',           -- manual, photo
  total_override_reason text,
  photo_url text,
  signature_url text,
  conference_at timestamptz,
  conference_by uuid
);

create table invoice_missing_items (
  id uuid primary key,
  invoice_id uuid not null references invoices(id),
  company_id uuid not null,
  client_id uuid not null,
  delivery_id uuid,
  product_id uuid,
  description text not null,
  qty numeric(12,3) not null,                      -- quantidade faltante
  unit_price_cents bigint,                         -- se conhecido
  discount_cents bigint not null default 0,
  reason text not null,                            -- estoque, avaria, recusa, outro
  replacement_status text not null default 'pending',
    -- pending, scheduled, replaced, credited, canceled
  replacement_delivery_id uuid,
  created_at timestamptz not null default now(),
  resolved_at timestamptz
);
```

- `invoices.final_total_cents = paper_total_cents − discount_cents − manual_discount_cents`.
- `invoice_missing_items` é a fila de **reposição**: o gestor inclui na próxima entrega ou marca como creditado.
- `delivery_items` têm `ordered_qty`, `delivered_qty`, `missing_qty` e `missing_reason`; a nota referencia o produto.
- Uma tabela de eventos (`invoice_conferences`) pode registrar quem conferiu, quando, com foto/assinatura; o status é derivado.
- NF-e: tabela `fiscal_documents` separada, com chave de acesso, XML, status e emissão; não confundir com a nota de conferência.

### Exemplo completo

- **Confeitaria**: nota 1234, total R$ 120,00. Faltou 1 caixa de doces (motivo: faltou no estoque) → desconto R$ 40,00 → final R$ 80,00. Cliente paga R$ 80,00 em dinheiro → `cash_received_cents=8000`, `payment_status=paid`; caixa esperado +R$ 80. O gestor vê "repor 1 caixa de doces" e inclui na próxima entrega. Se a nota já foi emitida por R$ 120, o gestor emite crédito de R$ 40.
- **Massas**: nota 5678, total R$ 64,00. Faltou 1 tela de 25 (motivo: avaria) → desconto R$ 10,00 → final R$ 54,00. Se faturado, conta a receber R$ 54; se pago em dinheiro, `cash_received_cents=5400`; o gestor repõe 1 tela de 25 na próxima.

---

## 8. Preço e cobrança por rota

| Rota | Unidade de venda | Preço | Cobrança |
|---|---|---|---|
| Confeitaria | Caixa | Por caixa | Dinheiro na conferência ou fatura |
| Massas | Tela de 25 / tela de 30 | **Por tela** | Dinheiro na conferência ou fatura |

- A massa é cobrada **por tela**, não por pão: 4 telas de 25 × R$ 10 + 2 telas de 30 × R$ 12 = R$ 64.
- Se faltou 1 tela de 25: desconto R$ 10; total final R$ 54.
- `units_per_package` (25/30 pães por tela) serve para **carga e produção**, não para a conta da cobrança.
- O preço é uma **fotografia** no momento da entrega; mudança futura não altera o passado.
- Embalagem **não é receita**; é ativo retornável. Se o cliente perder, o gestor pode cobrar reposição/calção — linha separada, não misturada com a venda.

---

## 9. O que o gestor vê

### Por cliente

- Produto entregue no período (caixas, telas 25/30; pães só para carga/produção).
- Embalagens: **recolheu sim/não**, saldo **estimado** e contagem do gestor quando precisar (caixas, telas 25/30 separadas).
- Total da nota, desconto, total final, dinheiro recebido e valores a receber.
- Extrato: cada visita, itens, valores, recolhimento, pagamento.
- Notas conferidas, divergentes e **itens faltantes** por visita.
- Alerta de saldo alto de embalagem ("cliente com 12 telas de 25 em atraso").

### Por motorista

- Caixa esperado × contado (sobre o total final).
- Descontos aplicados no turno; notas com crédito pendente.
- Embalagens no veículo (se controlado).
- Exceções: entrega parcial, recolhimento não informado, pagamento não informado, item faltante, nota divergente.
- Última sincronização e pendências.

### Por rota

- Tipo (confeitaria, massas, mista).
- Progresso, paradas, atrasos.
- Produtos e embalagens previstos vs realizados.
- Itens faltantes e motivo; notas a conferir.

### Nota fiscal

- **Total da nota**, **desconto**, **total final**, **dinheiro recebido** e **conta a receber**.
- Status por nota: a conferir, conferida, com desconto, paga, divergente, sem nota, cancelada.
- Itens da nota: pedido, entregue, faltante, valor do desconto, motivo.
- Desconto na hora: quem aplicou, quanto, motivo; desconto extra com aprovação.
- Se a nota foi emitida pelo valor cheio: quanto precisa de crédito/correção.
- Ações: conferir, corrigir, creditar, anexar foto, marcar sem nota.

### Cobrança

- Contas a receber por cliente/período.
- Extrato PDF/WhatsApp.
- Marcar pago (total/parcial), comprovante.
- PIX/boleto integrado na fase 2.
- NF-e separada, com contador.

---

## 10. Modelo de dados

### Produto vs embalagem

| Conceito | Exemplo | Campo |
|---|---|---|
| Produto | Caixa de confeitaria | `products.id`, `unit = caixa` |
| Produto | Tela de 25 pães | `products.id`, `unit = tela25` |
| Produto | Tela de 30 pães | `products.id`, `unit = tela30` |
| Embalagem | Caixa | `packaging_type = caixa` |
| Embalagem | Tela de 25 | `packaging_type = tela25` |
| Embalagem | Tela de 30 | `packaging_type = tela30` |
| Conversão | 1 tela 25 = 25 pães | `units_per_package = 25` (carga/produção, não cobrança) |

### Tabelas principais

```sql
create table products (
  id uuid primary key,
  company_id uuid not null,
  name text not null,
  unit text not null,                 -- caixa, tela25, tela30
  packaging_type text,                -- caixa, tela25, tela30
  units_per_package numeric(12,3),    -- 1, 25, 30 (carga/produção)
  active boolean not null default true
);

create table client_products (
  client_id uuid not null,
  product_id uuid not null,
  unit_price_cents bigint not null,
  valid_from date not null,
  valid_to date,
  primary key (client_id, product_id, valid_from)
);

create table deliveries (
  id uuid primary key,
  company_id uuid not null,
  client_id uuid not null,
  driver_id uuid not null,
  shift_id uuid not null,
  occurred_at timestamptz not null,
  status text not null,               -- delivered, partial, failed, closed
  original_total_cents bigint not null default 0,
  discount_cents bigint not null default 0,       -- itens faltantes
  final_total_cents bigint not null default 0,    -- original − desconto
  cash_received_cents bigint not null default 0,
  payment_status text not null        -- paid, pending, not_billable
);

create table delivery_items (
  id uuid primary key,
  delivery_id uuid not null references deliveries(id),
  product_id uuid not null,
  ordered_qty numeric(12,3) not null,
  delivered_qty numeric(12,3) not null,
  missing_qty numeric(12,3) not null default 0,
  missing_reason text,                -- estoque, avaria, cliente recusou
  unit_price_cents bigint,            -- snapshot
  source text not null                -- order, exception
);

create table packaging_movements (
  id uuid primary key,
  company_id uuid not null,
  client_id uuid not null,
  driver_id uuid,
  shift_id uuid,
  delivery_id uuid,
  container_type text not null,       -- caixa, tela25, tela30
  kind text not null,                 -- opening, left, collected, loaded, returned, counted, adjust
  qty integer not null,               -- estimado quando exact=false
  exact boolean not null default true,
  source text not null default 'driver_toggle', -- driver_toggle, manager_count, import
  occurred_at timestamptz not null,
  note text not null default ''
);
```

### Regras de integridade

- `tela25` e `tela30` são **saldos independentes**; nunca somar.
- `caixa` não vira pão; a conversão só existe se o produto for "pão".
- `packaging_movements.kind` segue o ledger atual (`left`, `collected`, `loaded`, `counted`, `adjust`), acrescido de `opening`/`returned` quando necessário.
- `collected` do motorista é **estimado** (`exact=false`): qty = esperado se "Sim", 0 se "Não". `counted` do gestor é exato.
- `delivery_items.unit_price_cents` é snapshot; `null` significa preço pendente.
- `deliveries.final_total_cents = original_total_cents − discount_cents`; `cash_received_cents` guarda o valor efetivamente recebido em dinheiro.
- `payments` e `cash_sessions` guardam o recebimento e o acerto; `invoices`/`invoice_missing_items` guardam a nota, o desconto, o final e a reposição (seção 7).
- `delivered_qty + missing_qty = ordered_qty` quando a falta é registrada.
- A cobrança usa o **total final** (nota − desconto); item faltante não é cobrado.
- Se a nota já foi emitida pelo valor cheio, o gestor emite crédito/correção; o app registra o desconto e o motivo.
- A nota é ligada à entrega por `invoices.delivery_id`; os itens da nota referenciam o mesmo `product_id`.
- `deliveries` é idempotente por `delivery_event_id` (não mostrado acima por brevidade).
- O saldo é sempre derivado; não existe coluna `balance` editável.

### Mapeamento com o app atual

| App atual | Novo modelo |
|---|---|
| `Containers.ALL` (`caixa`, `tela25`, `tela30`) | `container_type` |
| `trips.containers` / `routes.containers` | embalagens habilitadas por rota |
| `route_clients` (caixa/tela25/tela30) | pedido habitual por produto/embalagem |
| `movements` (`left`, `collected`, `loaded`, `counted`, `adjust`) | `packaging_movements` |
| `stops.payment_method` / `paid_at` | `payment_status` + `payments` + `cash_received_cents` |
| `invoices` / `invoice_missing_items` | nota, desconto, total final, reposição e conta a receber |
| `Containers.balance` | saldo por cliente |
| `Containers.remaining` | sobra de produto no veículo; custódia de embalagem é um cálculo separado |

---

## 11. Regras de negócio

### Confeitaria

- Pedido por caixa; preço por caixa.
- A nota é de papel, **por cliente/entrega**, e vai **dentro da caixa**; o cliente confere visualmente na entrega.
- O app **preenche o total e as faltas na hora** (sem XML); a foto é opcional.
- Sem falta: total = valor da nota.
- Com falta: desconto por item; **total final = nota − desconto**.
- Se o cliente paga em dinheiro no ato: **Recebi** usa o total final; o caixa esperado soma o final.
- Se o cliente é faturado: o total final vira conta a receber.
- Embalagem deixada = caixas entregues; recolhida = caixas vazias do saldo.
- Caixa perdida/quebrada: ajuste de saldo com motivo; cobrança de reposição é decisão do gestor.

### Massas

- Pedido por tela 25/30; **preço por tela**, não por pão.
- Nota de papel, **por cliente/entrega**, preenchida na hora; sem falta, total = nota; com falta, desconto por tela e total final.
- Se o cliente paga em dinheiro: **Recebi** usa o final; se faturado, o final vira conta a receber.
- Embalagem deixada = telas entregues; recolhida = telas vazias.
- Caixas em clientes de massa: embalagem opcional; só aparece quando há saldo/configuração.
- Troca 1:1: o esperado é recolher o mesmo que entregou.
- Se o cliente devolve menos: saldo aumenta; gestor vê.
- Se devolve mais: saldo diminui (embalagens antigas); normal.
- Telas 25 e 30 não se compensam.

### Desconto na hora

- `desconto = Σ (qty × unit_price_cents)` quando o preço é conhecido.
- `total_final = total_nota − desconto − desconto_extra`.
- O motorista só marca **qual item e quanto faltou**; o app calcula pelo catálogo ou recebe o valor do desconto.
- Desconto extra/arredondamento é exceção com motivo; o gestor vê e aprova se necessário.
- Se o cliente paga menos que o final, registra o valor real e a diferença; o gestor revisa.
- Se o item não tiver preço no catálogo, o motorista digita o **valor do desconto** a partir do papel; o gestor revisa. O motorista não inventa valor sem base no papel.
- Se a nota já foi emitida pelo valor cheio, o gestor emite **crédito/correção**; o app registra o desconto e o motivo.
- Como a nota vai na caixa, o normal é ela **já estar emitida**; o desconto na hora precisa de tratamento fiscal (crédito/correção) pelo gestor/contador.
- Se a nota é emitida depois da conferência, o valor final já sai certo.

### Dinheiro

- Cliente que confere e paga no ato: **Recebi/Não recebi** sobre o **total final**.
- Cliente faturado: sem tela de dinheiro; o final vira conta a receber.
- Dinheiro recebido a menor/maior: exceção **"Outro valor"**; gestor revisa.
- Caixa do motorista: `esperado` = soma dos valores finais recebidos em dinheiro; `contado`; divergência registrada.

### Embalagens

- Recolhimento é **sim/não**; o motorista não conta telas nem caixas.
- Saldo por cliente é **estimado**; o gestor corrige com contagem e ajuste quando precisar.
- Custódia no veículo (opcional) também é estimada; o depósito confere.
- Telas de 25 e 30 são separadas; caixas não viram pães.
- Não bloquear entrega/recolhimento por saldo; o gestor decide cobrança/calção.

### Itens faltantes

- O motorista só ajusta o que faltou; item faltante **não é cobrado**.
- `reason` é uma etiqueta (estoque, avaria, recusa), não texto livre.
- Falta de item não bloqueia a entrega; o gestor vê a lista, o impacto e a **reposição pendente**.
- A reposição pode ser incluída na próxima ordem ou marcada como creditada/cancelada.
- Se o item não está na lista, **"Outro item"** (foto/áudio/nome curto); o gestor completa.

### Nota fiscal

- A nota é de papel, **por cliente/entrega**, e vai **dentro da caixa**; a conferência é visual com o cliente.
- O app mostra o campo de **total da nota**; o motorista digita o valor do papel e marca as faltas.
- **Não há XML**; o app não reproduz a nota inteira: total + faltas + desconto bastam.
- Divergência de preço/quantidade vai para o gestor; o motorista não edita preço unitário.
- A cobrança usa o **total final**; se a nota foi emitida pelo valor cheio, o gestor emite crédito/corrige.
- Nota faltando ou cancelada não bloqueia a entrega; o gestor resolve.
- NF-e é integração separada; a nota de conferência não é documento fiscal.

---

## 12. Simplicidade: como não voltar ao formulário

| Situação | Toques |
|---|---|
| Confeitaria, nota ok, faturado | 2–3 (parada + confirmar total) |
| Confeitaria, nota ok, dinheiro | 3–4 (+ Recebi) |
| Massas, nota ok, faturado | 2–3 |
| Massas, nota ok, dinheiro | 3–4 |
| Faltou item, faturado | 6–8 (item + quantidade + motivo + confirmar) |
| Faltou item, dinheiro | 7–9 (+ Recebi) |
| Recolheu as vazias? | 1 (Sim ou Não) |
| Recolheu caixas e telas | 2 (um sim/não para cada) |
| Cliente fechado | 3 (Teve problema + motivo + confirmar) |
| Dinheiro não recebido | 2 (Conferir + Não recebi) |
| Sem nota, tudo certo, dinheiro | 3–4 (Tudo certo + Recebi) |

**Regras de UI:**

- Mostrar só os tipos da rota/cliente.
- Total da nota digitado do papel; entrega esperada pré-preenchida; recolhimento é **sim/não**, sem quantidade.
- **Conferir e receber** (ou **Conferir**, se faturado) como botão principal quando há nota; **Tudo certo** quando não há.
- **Faltou item** abre só a lista de itens; **Recolheu?** é um toque sim/não, sem contadores.
- Não mostrar saldo nem "conta a receber" para o motorista; mostrar **total da nota e total final** quando ele precisa receber.
- Desconto é calculado pelo app; o motorista não edita preço unitário.
- Rótulos explícitos: "caixas vazias", "telas de 25 vazias" — nunca só "caixas".

---

## 13. Indicadores

| Métrica | Meta |
|---|---|
| Paradas no caminho padrão (nota ok/tudo certo) | > 80% |
| Tempo por parada | < 15 s sem nota; < 20 s com nota |
| Divergência de caixa | < 1% |
| Divergência na contagem periódica de embalagens | < 2% dos clientes |
| Recolhimento informado (sim/não) | 100% das paradas com embalagem |
| Preço pendente | < 2% das entregas |
| Notas conferidas | > 95% |
| Itens faltantes registrados por item | 100% |
| Desconto na hora sem erro de cálculo | > 98% |
| Notas emitidas com crédito pendente | < 2% |
| Divergências de nota resolvidas | < 2% |
| Tempo de conferência da nota | < 20 s |
| Reclamação de cobrança | < 1% |

---

## 14. Fases

### Fase 1 — piloto

- Rotas com embalagens habilitadas (caixa; tela25 + tela30; caixa opcional).
- Nota de papel **por cliente/entrega**; total **digitado do papel**, faltas e motivo na hora, sem XML.
- **Faltou item** com catálogo curto de produtos, quantidade e **motivo obrigatório**, com desconto e total final; "Outro" como exceção.
- Dinheiro **Recebi/Não recebi** sobre o total final; caixa esperado.
- Recolhimento em **um toque sim/não**, sem contagem.
- Saldo de embalagem por cliente **estimado**; contagem do gestor quando precisar.
- Fechamento e cobrança manual no web.
- Extrato do cliente com nota, desconto, final, recebimentos e **reposições pendentes**.

### Fase 2 — custódia e cobrança integrada

- Custódia no veículo/depósito e **contagem periódica** para corrigir a estimativa.
- Calção/reposição de embalagem.
- PIX/boleto integrado; conciliação.
- Pagamentos parciais; desconto extra com aprovação.
- Alertas de saldo alto de embalagem.
- OCR/IA da nota no backoffice, com revisão.
- Crédito/correção de nota; tratamento de mais de uma nota no dia, se houver.
- Reposição automática na próxima ordem ou decisão do gestor.
- Assinatura digital ou foto da nota assinada.

### Fase 3 — ativos e escala

- QR/código nas caixas/telas (opcional; pode complicar).
- Portal do cliente.
- NF-e.
- Otimização de rota.

**Cuidado:** colocar QR em cada caixa/tela é tentador, mas adiciona um toque por embalagem e manutenção física. Só faça se o volume de perda justificar.

---

## 15. Decisões pendentes

Estas respostas mudam o modelo:

1. **Preço da massa**: confirmado **por tela** (25/30). Quais valores por tela e por cliente?
2. **"Recolher"**: é sempre embalagem vazia? Existe devolução de produto não vendido? (São eventos diferentes.)
3. **Caixa da confeitaria**: é o mesmo tipo físico da caixa que aparece nas rotas de massa, ou são tamanhos/modelos diferentes? (Podem ser `caixa_confeitaria` e `caixa_massa`.)
4. **Calção/depósito**: o cliente paga algo pela caixa/tela? Quem paga a perda?
5. **Contagem**: o motorista conta as vazias ou confirma "todas"? (Recomendo confirmar "todas" e contar só na exceção.)
6. **Troca**: a massa é troca 1:1 na entrega ou o cliente acumula saldo?
7. **Carga inicial**: o depósito controla a saída de embalagens vazias? (Se não, comece só com saldo por cliente.)
8. **Dinheiro**: quais clientes conferem e pagam no ato? A regra é por cliente, não por rota.
9. **Nota fiscal**: quais clientes têm a nota dentro da caixa? Todos os faturados ou só alguns?
10. **Emissão da nota**: a nota é emitida **antes** (vai na caixa) ou **depois** da conferência? Se antes, o desconto na hora exige crédito/correção fiscal.
11. **Desconto**: é só por item faltante ou também negociação/arredondamento? Qual o limite e quem aprova?
12. **Assinatura**: é exigida? Digital no app ou foto da nota assinada?
13. **Divergência**: a cobrança usa o **total final** (nota − desconto)? Confirmar.
14. **Nota por entrega**: confirmado uma por cliente/entrega. Existe caso de mais de uma nota no mesmo dia? (Se sim, tabela de vínculo.)
15. **NF-e**: está no escopo? Qual provedor/contador?
16. **Reposição**: o item faltante entra automaticamente na próxima ordem ou o gestor decide?

---

## 16. O que não fazer

- **Não** usar "caixa" para produto e embalagem sem distinguir.
- **Não** mostrar os três tipos de embalagem em toda parada.
- **Não** obrigar o motorista a contar telas/caixas; só **sim/não** se recolheu.
- **Não** tratar o saldo estimado como exato; contagem é do gestor.
- **Não** converter caixa em pão; telas 25 e 30 são separadas.
- **Não** misturar saldo de embalagem com receita.
- **Não** bloquear entrega/recolhimento por saldo.
- **Não** esconder dinheiro devido ao motorista.
- **Não** mostrar saldo, tabela de preço ou conta a receber para o motorista; mostrar **total da nota e total final** quando ele precisa receber.
- **Não** pedir ao motorista para digitar nome de item, preço ou imposto.
- **Não** cobrar item faltante.
- **Não** confirmar nota divergente no automático.
- **Não** confundir conferência de nota com emissão de NF-e.
- **Não** exigir assinatura em toda entrega.
- **Não** cobrar automaticamente de leitura de OCR/IA sem revisão.
- **Não** assumir que toda rota tem todos os tipos.
- **Não** colocar QR em cada embalagem antes de medir a perda.
- **Não** tratar "recolhi" como "vendido"; são coisas diferentes.
- **Não** pedir ao motorista para calcular desconto de cabeça.
- **Não** deixar o motorista editar preço unitário.
- **Não** cobrar o total cheio da nota quando há falta/desconto.
- **Não** ignorar o crédito/correção quando a nota já foi emitida pelo valor cheio.
- **Não** exigir calculadora, planilha ou conta de cabeça na frente do cliente.
- **Não** exigir XML: a nota é de papel, por cliente.
- **Não** obrigar o motorista a digitar a nota inteira; total + faltas bastam.
- **Não** depender de OCR/foto para fechar a conta.
- **Não** tratar o app como emissor da nota fiscal; o papel é a via do cliente.

---

## 17. Próximos passos

1. **Responder às decisões pendentes** (principalmente emissão da nota, desconto, reposição e tipo de caixa).
2. **Modelar as duas rotas** com produtos, embalagens, nota por entrega, descontos, reposição e políticas de recolhimento.
3. **Prototipar o preenchimento na hora**: total digitado + faltas + motivo + desconto + Recebi + recolhimento sim/não; testar com 2 motoristas e 2 clientes.
4. **Piloto em uma rota de cada tipo**, comparando recolhimento sim/não, contagem periódica, caixa, desconto e total do papel × app com a planilha atual.
5. **Só depois** evoluir para custódia no veículo, calção, OCR/IA, crédito fiscal e cobrança integrada.

Se quiser, o próximo artefato pode ser o **modelo de dados detalhado** (produtos, embalagens, políticas) ou o **protótipo das duas telas de parada** para testar com os motoristas. O modelo resolve a base; o protótipo responde se o motorista consegue usar sem contar tudo.
