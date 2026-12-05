# Análise: simplicidade radical para o motorista

**Data:** 04/12/2026  
**Tipo:** análise de produto e UX (sem implementação)  
**Complementos:** [ANALISE-SISTEMA-WEB.md](ANALISE-SISTEMA-WEB.md) — arquitetura, backend e tempo real; [ANALISE-FECHAMENTO-COBRANCA.md](ANALISE-FECHAMENTO-COBRANCA.md) — resumo do dia e cobrança; [ANALISE-OPERACAO-CAIXAS-TELAS.md](ANALISE-OPERACAO-CAIXAS-TELAS.md) — caixas, telas e nota fiscal.

---

## Premissas

- Motoristas com **pouca familiaridade com sistemas de gestão** — não com celular. Eles usam WhatsApp, câmera e mapas; o problema não é o aparelho, é o app corporativo.
- Turno de rua, mãos ocupadas, sol na tela, pressa, interrupção o tempo todo.
- Cada parada precisa ser registrada em **segundos**, não em minutos.
- O gestor fica no escritório, com computador e internet; o motorista fica na rua, muitas vezes sem sinal.
- O objetivo é **operação interna**, com 3 a 20 motoristas.

**Teste de simplicidade:** um motorista que nunca viu o app consegue, sem ajuda, começar o dia, entregar três paradas e terminar o dia? Se precisar de treinamento, o desenho falhou.

---

## 1. Resumo executivo

O caminho mais simples **não é ensinar o motorista a usar o sistema atual**. É **tirar o sistema do caminho dele**.

Três decisões resolvem a maior parte do problema:

1. **Separar os papéis**: o **app do motorista serve para executar**; o **painel web serve para gerenciar**. O motorista não vê clientes, rotas, relatórios, backup, configurações nem mapas.
2. **Caso comum em dois toques**: abrir a parada e tocar em **Entreguei tudo** (ou **Conferir e receber**, quando há nota). Sem digitar, sem escolher forma de pagamento toda vez, sem contar embalagem, sem marcar chegada separada.
3. **Exceção à vista, não formulário**: **Faltou item** abre só os itens; **Teve problema** cobre fechado/voltar/não deu; **Recebi** resolve o dinheiro; o resto fica escondido.

O app atual foi desenhado para o **dono**, que conhece o negócio e quer controle. Para um motorista contratado, ele tem menus demais, campos demais e palavras demais. A boa notícia: **quase tudo isso pode sair do app e ir para a web**, e o que fica já existe e funciona offline.

**Impacto no prazo:** a simplificação não encurta o backend, mas evita o pior risco do projeto — o motorista não adotar o app e o mapa em tempo real ficar sem dados. O MVP continua em **7 a 10 semanas**; com escopo reduzido (sem notas/embalagens no piloto), **5 a 7 semanas**.

---

## 2. Diagnóstico: o que pesa hoje para um motorista

O app atual é competente, mas foi feito para uma pessoa que conhece cada canto. Um motorista contratado não tem esse contexto.

| O que existe hoje | Por que pesa | Para onde deve ir |
|---|---|---|
| **Menu "Mais" com 15+ itens** (clientes, histórico, rotas, PDF, anotações, backup, restaurar, geocodificar, produtos, Gemini, configurações, sair) | O motorista não sabe o que é backup, Gemini ou geocodificar; e não precisa saber | Web do gestor |
| **Tela de parada com 6 contadores** (3 entregues + 3 recolhidos), nota fiscal, observação, spinner de pagamento, checkbox "já recebi" e 3 botões | ~10 controles para o caso comum, que é "entreguei tudo" | Contadores só na exceção |
| **Pagamento perguntado em toda entrega** com spinner "Não informado / Dinheiro / PIX / Boleto" + checkbox | Duas decisões por parada, mesmo quando o cliente já tem forma combinada | Forma pré-configurada; só confirmar dinheiro |
| **"Cheguei" separado de "Atender"** | Um toque a mais e uma dúvida: "já cheguei, e agora?" | Abrir a parada já é chegada |
| **Mapa dentro do app** | Consome bateria, dados e atenção; o motorista já usa Waze/Maps | Botão **Navegar**; mapa só no painel |
| **Carga do dia, retornos, histórico, resumo, PDF** | Tarefas de gestão no aparelho de quem está dirigindo | Web do gestor |
| **Palavras técnicas**: saldo, movimentação, itinerário, percurso, backup, restaurar, sincronizar | Vocabulário de sistema, não de entrega | Linguagem de rua |
| **Sem separação de papel** | O motorista vê tudo o que o dono vê | Modo motorista ou app separado |

### O princípio

> O motorista não precisa entender o sistema. Ele precisa saber **qual é a próxima parada**, **o que entregar** e **onde tocar para confirmar**.

Simplicidade não é remover controle. É **esconder a complexidade de quem não precisa dela** e manter o registro essencial acontecendo nos bastidores.

---

## 3. A separação que resolve: app executa, web gerencia

```
┌──────────────────────────────┐         ┌──────────────────────────────┐
│ APP DO MOTORISTA             │         │ PAINEL WEB DO GESTOR         │
│                              │         │                              │
│ • Rota de hoje               │         │ • Clientes, rotas, pedidos   │
│ • Navegar                    │         │ • Atribuir e remanejar       │
│ • Entreguei / Problema       │         │ • Mapa ao vivo               │
│ • Recebi em dinheiro         │         │ • Embalagens e saldos        │
│ • Terminar o dia             │         │ • Notas, PDFs, fechamento    │
│                              │         │ • Relatórios e backup        │
└──────────────┬───────────────┘         └──────────────▲───────────────┘
               │  sincroniza sozinho                    │
               └──────────────► API ◄───────────────────┘
```

**Regra:** se a tarefa é **executar a entrega**, fica no app. Se é **planejar, conferir, cobrar ou analisar**, fica na web.

Isso tem uma consequência forte: **o app pode ser muito menor**. Ele deixa de ser um "mini ERP" e vira uma lista de paradas com três botões.

### Uma implementação ou duas?

| Opção | Prós | Contras |
|---|---|---|
| **Modo Motorista dentro do app atual** | Reaproveita o banco, o offline e as regras; uma instalação só | A tela atual é monolítica; esconder recursos exige disciplina |
| **App novo, fino, só do motorista** | UI realmente simples; código pequeno; fácil testar | Duas bases para manter; sincronização compartilhada |

**Recomendação:** começar com **Modo Motorista** no app atual (rápido e de baixo risco) e, se a manutenção ficar pesada, extrair um app fino depois. O importante é que o motorista **não veja** o modo gestor: ele entra por um PIN/long-press do dono, não por um menu.

---

## 4. A jornada essencial

### Tela 1 — Hoje

```
┌──────────────────────────────┐
│ Rota de hoje                 │
│ 18 paradas • 7 feitas        │
│                              │
│  Próxima: Padaria Central    │
│                              │
│  ┌────────────────────────┐  │
│  │     COMEÇAR O DIA      │  │
│  └────────────────────────┘  │
│                              │
│  Ver todas as paradas        │
│  Ajuda                       │
└──────────────────────────────┘
```

- Se o dia já começou, o botão vira **Continuar** e mostra a próxima parada.
- Se a rota ainda não foi baixada: "Conecte uma vez para baixar a rota" + **Falar com o gestor**.
- **Nada mais.** Sem mapa, sem clientes, sem histórico, sem configurações.

### Tela 2 — Parada

```
┌──────────────────────────────┐
│ 1. Padaria Central           │
│ Rua das Flores, 123          │
│ 2 caixas • 4 telas de 25     │
│                              │
│  ┌────────────────────────┐  │
│  │        NAVEGAR         │  │
│  └────────────────────────┘  │
│  ┌────────────────────────┐  │
│  │     ENTREGUEI TUDO     │  │
│  └────────────────────────┘  │
│  ┌────────────────────────┐  │
│  │     TEVE PROBLEMA      │  │
│  └────────────────────────┘  │
└──────────────────────────────┘
```

- Abrir a parada **é** a chegada. Não existe botão "Cheguei".
- **Entreguei tudo** assume o pedido e as embalagens previstas. É o botão grande, no polegar.
- Se o cliente tem nota, o app mostra o campo **total da nota** (digitado do papel) e o botão principal vira **Conferir e receber**; **Faltou item** fica visível ao lado; **Recolheu?** (sim/não) e **Navegar** são secundários.
- **Faltou item** mostra **quais itens**; o motorista ajusta só a quantidade e o app calcula **desconto e total final**.
- **Teve problema** abre os motivos de não entrega: *estava fechado*, *voltar depois*, *não deu para entregar*; **Recolheu?** é uma ação separada (sim/não).
- O motorista vê **total da nota e total final**, não a tabela de preços.
- A ordem é sugestão: em **Ver todas as paradas**, o motorista pode abrir qualquer uma; não precisa reordenar com setas.

### Tela 3 — Como recebeu (folha, só quando há dinheiro)

```
┌──────────────────────────────┐
│ Receber R$ 48,00             │
│ (valor já com desconto)      │
│                              │
│  ┌────────────────────────┐  │
│  │        RECEBI          │  │
│  └────────────────────────┘  │
│  ┌────────────────────────┐  │
│  │      NÃO RECEBI        │  │
│  └────────────────────────┘  │
│  Outra forma                 │
└──────────────────────────────┘
```

- A forma de pagamento vem **pré-configurada por cliente** na web.
- Se for "sem cobrança" ou "já pago", essa tela **não aparece**.
- Se for dinheiro, o motorista só confirma **Recebi**; o valor já está calculado.
- As quatro opções (dinheiro, PIX, boleto, já pago) ficam em **Outra forma**, para quando o cliente **não tem forma definida** ou muda de ideia.

### Fim do dia (diálogo)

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
│  │   AINDA TENHO PARADA   │  │
│  └────────────────────────┘  │
└──────────────────────────────┘
```

- O resumo é curto e em dinheiro, não em "movimentações".
- Se houver pendências, o app pergunta uma vez; não bloqueia.
- Depois: "Tudo enviado. Bom descanso." Sem botão de sincronizar.

---

## 5. Regras de ouro de cada tela

### Uma decisão por tela

O motorista não deve escolher entre cinco caminhos. Cada tela tem **uma ação principal** e, no máximo, **duas secundárias**.

### Padrão preenchido, exceção explícita

- Quantidades vêm do pedido.
- Embalagens a deixar vêm do pedido; a recolher vêm de uma expectativa por cliente (se não houver, o padrão é zero e o motorista ajusta se recolheu).
- Forma de pagamento vem do cadastro.
- Nota fiscal: só aparece se o cliente exige nota.
- Observação: vazia, opcional, por voz ou por etiqueta.

O motorista só toca no que **não** é padrão. Isso reduz o caso comum a dois toques.

### Sem digitar no caminho principal

- Nada de teclado para nome, endereço, quantidade ou observação.
- Quantidade: botões **− / +** grandes, já preenchidos.
- Observação: **etiquetas prontas** ("portão fechado", "faltou pão", "falar com o gerente") + **áudio de 5 segundos** para quem quiser detalhar.
- Se precisar de texto livre, é a exceção, não a regra.
- **Cliente novo** é a exceção: em **Ver todas as paradas → Cliente novo**, o motorista informa o nome, confirma o GPS e tira uma foto; o gestor completa o cadastro.

### Sem mapa no app do motorista

- O mapa é do gestor.
- **Navegar** abre Waze ou Google Maps, que o motorista já conhece.
- Isso economiza bateria, dados, código e uma tela inteira para aprender.
- Se o motorista quiser ver o traçado, "Ver no mapa" fica escondido em Ajuda, não no caminho.
- **Pré-requisito:** abrir o Waze coloca o app em segundo plano; o rastreamento só continua com o foreground service descrito na [análise de arquitetura](ANALISE-SISTEMA-WEB.md). Sem isso, "Navegar" interrompe o rastro.

### Sem chegada separada

- Tocar na parada abre o atendimento. O horário de abertura e a posição já registram a chegada.
- Geofence pode **sugerir** ("Você está na Padaria Central"), mas nunca abrir sozinho nem marcar entrega.
- No app atual, o aviso de chegada após ~5 s parado é um **atalho**: ele abre a parada, mas não é uma etapa obrigatória. Ver [ANALISE-ROTAS-CHEGADA.md](ANALISE-ROTAS-CHEGADA.md).
- Menos um toque, menos uma dúvida.

### Pagamento pré-configurado

- Na web, o gestor define: dinheiro, PIX, boleto ou sem cobrança.
- O app mostra **"Receber R$ 48,00"** com um botão.
- Se o cliente mudar de ideia, "Outra forma" resolve; não é a pergunta padrão.

### Embalagens sem contagem

- O pedido já diz o que sai; o recolhimento é **sim/não**: “Recolheu as vazias? [Sim] [Não]”.
- **Entreguei tudo** assume o previsto; o motorista **não conta** telas nem caixas.
- Se não recolheu, o gestor vê e lembra na próxima; o saldo é **estimado** e o gestor corrige com contagem periódica.
- O motorista **não vê saldo**; o gestor vê na web.

### Nota fiscal sem digitação

- A nota é de **papel, por cliente/entrega**, e vai **dentro da caixa**; o cliente confere visualmente.
- O motorista **digita o total da nota** no teclado numérico e toca **Conferir e receber**.
- Se faltou, o app mostra um **catálogo curto** (doces, salgados, tela 25, tela 30, outro); o motorista marca **qual item, quantas unidades e o motivo**.
- O app calcula (ou recebe) o **desconto** e mostra o **total final**.
- **Não há XML e não há modelo por cliente**; o motorista não digita a nota inteira, preço unitário, imposto ou número da nota.
- O **motivo é obrigatório**: é o que o gestor usa para **repor na próxima entrega**.
- Se o cliente paga em dinheiro no ato, **Recebi** usa o total final; se é faturado, o final vira conta a receber.
- Se a nota foi emitida pelo total, o gestor emite crédito/corrige; se é emitida depois, o final já sai certo.
- O motorista vê **total da nota** e **total final**, não a tabela de preços.
- Foto da nota é opcional; assinatura só se o cliente exigir.
- Detalhes das regras: [ANALISE-OPERACAO-CAIXAS-TELAS.md](ANALISE-OPERACAO-CAIXAS-TELAS.md), seção 7.

---

## 6. O que sai do app do motorista

| Recurso | Motivo | Onde fica |
|---|---|---|
| Cadastro completo de clientes | Não é tarefa de rua; endereço e pedido são do gestor | Web (fallback: nome + GPS + foto no app) |
| Criação/edição de rotas | Planejamento é do gestor | Web |
| Histórico e relatórios | Consulta de gestão | Web |
| PDFs e compartilhamento | Relatório é do escritório | Web |
| Backup e restauração | O servidor é o backup | Web |
| Configurações, chave Gemini, geocodificação | Suporte técnico | Web/gestor |
| Mapa embutido | Bateria, dados e atenção | Web (mapa ao vivo) e Waze/Maps |
| Saldos e conferência de embalagens | Contabilidade, não entrega | Web |
| Importação/OCR da nota fiscal | Processamento e revisão são do backoffice | Web; o motorista só confere |
| "Retornos" como tela separada | Mais um menu | Mesma lista de paradas, com etiqueta |
| "Carga do dia" completa | Conferência de carga é do depósito | Web ou uma tela única de "Está tudo aqui" |
| Chat | Complexidade e distração | WhatsApp |
| Gamificação, ranking, badges | Não resolve o problema e pode constranger | Nada |

**Regra de ouro:** se o motorista não usa aquilo **durante a entrega**, não fica no app dele.

---

## 7. O que fica — e por quê

Não dá para simplificar removendo o que protege o negócio. Estes registros ficam, mas **invisíveis no caminho comum**:

| Registro | Por que fica | Como fica simples |
|---|---|---|
| Resultado da entrega (entregue, parcial, fechado, voltar depois) | Base do fechamento e da cobrança | Botão **Entreguei tudo** + **Não deu** |
| Entregas, faltas e recolhimento | Evita prejuízo e corrige a próxima | **− / +** só para faltas; **Recolheu?** é um toque sim/não |
| Nota fiscal e itens faltantes | Conferência e cobrança | **Conferir e receber** com total digitado; **Faltou item** só na exceção; motivo obrigatório; desconto e final calculados |
| Reposição de faltas | Explica a diferença da nota e corrige a próxima entrega | O gestor inclui na próxima ordem; o motorista vê como item normal |
| Desconto na hora | Cliente confere e paga o valor correto | App calcula; motorista não faz conta |
| Dinheiro recebido | Acerto de caixa | **Recebi** com o **valor final** pronto |
| Horário e posição | Auditoria e comprovação | Automáticos |
| Rastro do turno | Segurança e gestão | Automático em segundo plano |
| Observação | Contexto para o gestor | Etiquetas + áudio opcional |
| Desfazer (5 s) | Erro de toque é comum | Um aviso curto com **Desfazer** |

**O que não se remove:** confirmação humana da entrega. Geofence pode sugerir, mas **nunca** marcar entrega sozinho — GPS erra, porta fechada não é entrega, e o prejuízo cai no motorista.

**O motorista não "manda o resumo" manualmente:** cada parada vira um evento e o servidor monta o resumo; **Terminei** faz a conferência final e o envio. O fechamento e a cobrança estão detalhados em [ANALISE-FECHAMENTO-COBRANCA.md](ANALISE-FECHAMENTO-COBRANCA.md).

---

## 8. Padrões de interação para pouca familiaridade e pouco tempo

### Toques e tempo

| Situação | Meta |
|---|---|
| Começar o dia | 1 toque |
| Entrega comum | 2 toques (abrir parada + **Entreguei tudo**) |
| Entrega com dinheiro | 3 toques |
| Entrega com falta | 4–6 toques (item + quantidade, só na exceção) |
| Nota ok, faturado | 2–3 toques (parada + confirmar total) |
| Nota ok, dinheiro | 3–4 toques (+ **Recebi**) |
| Faltou item, faturado | 6–8 toques (item + quantidade + motivo + confirmar) |
| Recolheu as vazias? | 1 toque (Sim/Não) |
| Faltou item, dinheiro | 7–9 toques (+ **Recebi**) |
| Não entregue | 3 toques (parada + motivo + confirmar) |
| Terminar o dia | 2 toques |
| Tempo por parada | **menos de 15 s sem nota; menos de 20 s com nota** |

- **Nenhuma ação espera a internet**: o botão responde na hora e sincroniza depois.
- Depois de confirmar, a **próxima parada aparece sozinha**; não é preciso voltar para uma lista.

**Exemplo real:** com o app aberto na Padaria Central, o motorista toca em **Entreguei tudo**, depois em **Recebi** (R$ 48) e o app já mostra a próxima parada. Três toques, menos de 10 segundos.

### Visual

- Botão principal com **64 dp de altura**, largura total, na metade inferior da tela.
- Títulos **20–24 sp**, corpo **16–18 sp**; contraste alto para sol.
- **Ícone + texto**, nunca só ícone; nunca abreviação ("Entreguei", não "Entr.").
- No máximo **3 ações** por tela.
- Verde para ação principal, âmbar para atenção, vermelho só para destruir.
- Funciona com **luva**: alvos grandes, sem long-press, sem arrastar.
- **Frases de até 6 palavras**, ícones consistentes e áudio opcional; não dependa de leitura longa para concluir.
- Sem rolagem no caminho principal; se rolar, o botão principal fica fixo.

### Linguagem

| Não diga | Diga |
|---|---|
| Itinerário / percurso | Rota de hoje / dia |
| Movimentação | Entreguei / recolhi |
| Saldo | (não mostrar) |
| Sincronizar | Enviando… / Tudo salvo |
| Backup / restaurar | (não mostrar) |
| Geofence | Você chegou? |
| Entrega parcial | Faltou item |
| Cliente fechado | Estava fechado |
| Não realizada | Não deu para entregar |
| Finalizar percurso | Terminei o dia |
| Não informado | (não mostrar) |

### Confiança e erro

- Não usar "erro", "falha", "timeout", "servidor".
- Sem internet: **"Sem internet. Está tudo salvo no celular. Vai enviar sozinho."**
- Enviando: **"Enviando…"** com uma seta, sem bloquear a tela.
- Tudo enviado: **"Tudo salvo"** com um check.
- Se algo falhar de verdade: **"Não conseguimos enviar. Suas entregas estão salvas. Toque em Ajuda."** — e o gestor vê o status no painel.
- Confirmação extra só para **Terminar o dia** e ações destrutivas; no resto, **Desfazer** de 5 segundos resolve.

---

## 9. Falhas, suporte e confiança

O motorista não deve ser o técnico do sistema. O gestor precisa conseguir diagnosticar **sem perguntar** ao motorista.

| Situação | O que o motorista vê | O que o gestor vê |
|---|---|---|
| Sem internet | "Sem internet — salvo no celular" | Última sincronização, pendências |
| GPS desligado | Nada no caminho; "Localização desligada" só em Ajuda | Sem posição; alerta |
| Bateria fraca | "Conecte o carregador" | Bateria do aparelho |
| Permissão revogada | "Peça ajuda ao gestor" + WhatsApp | Versão do app, permissão, último contato |
| App fechado/crash | Reabre e continua de onde parou | Última posição e horário |
| Rota não baixada | "Conecte uma vez para baixar a rota" | Rota não sincronizada |
| Servidor fora | "Salvo no celular; enviaremos depois" | Fila de ingestão, alerta |
| Celular perdido | Usa o aparelho reserva | Revoga dispositivo, acompanha |

**Ajuda em um toque:** botão **Ajuda** na tela Hoje abre WhatsApp para o gestor com contexto pronto: "Sou o João, rota Pães • Mauá, parada 7, problema: __". Sem formulário, sem ticket.

**Status no painel:** última posição, última sincronização, bateria, versão do app, GPS ligado, pendências. É o que o suporte precisa; o motorista não precisa saber nada disso.

---

## 10. Implantação: aparelho, pareamento e treinamento

### Aparelho: dedicado ou pessoal?

| | Aparelho da empresa | Aparelho pessoal (BYOD) |
|---|---|---|
| Simplicidade para o motorista | **Alta**: já vem configurado | Média: cada aparelho é diferente |
| Bateria e segundo plano | Controláveis | Variam por fabricante |
| LGPD | Mais simples: uso corporativo | Dados pessoais e profissionais misturados |
| Custo | R$ 700–1.000 por motorista + chip | Sem custo de hardware |
| Suporte | Um modelo só | Muitos modelos e versões |

**Recomendação:** se o orçamento permitir, **aparelho dedicado** com chip de dados, suporte veicular e carregador. Para quem tem pouca familiaridade e pressa, um aparelho que já abre na rota do dia vale mais do que qualquer treinamento.

Se for BYOD: o gestor configura (login, permissões, bateria, notificações), documenta o modelo e testa antes de entregar. Nunca peça ao motorista para "ir nas configurações e liberar".

### Pareamento sem senha

- O gestor instala, abre o app e lê um **QR code** do painel; o aparelho fica pareado ao motorista.
- Nada de senha digitada na rua, nada de "esqueci a senha".
- Troca de aparelho: gestor revoga o antigo e pareia o novo.
- O motorista não vê "conta", "empresa" ou "login".

### Primeiro dia

1. **Antes de entregar o aparelho**: gestor configura rota do dia, testa uma parada falsa e confere bateria/carregador.
2. **Primeira abertura**: três telas com desenho e uma frase cada; botão **Começar**. Menos de 30 segundos.
3. **Modo treino**: duas paradas falsas, sem gravar no servidor; o motorista pratica e sai.
4. **Cartão de bolso** plastificado no veículo: 3 figuras — *Começar*, *Entreguei tudo*, *Terminei*. Sem texto técnico.
5. **Vídeo de 60 segundos** no WhatsApp; sem manual de 20 páginas.
6. **Primeiro dia acompanhado**: gestor ou motorista experiente vai junto na primeira rota; depois, suporte por WhatsApp.

### Atualizações

- Atualização automática via Play Store interna ou MDM; o motorista não baixa APK.
- Se houver mudança de contrato da API, o app mostra "Atualize para continuar" com um botão; nunca pede para "limpar dados" ou "reinstalar".
- Mudanças pequenas de texto/feature flag via servidor, sem nova versão.

---

## 11. Escopo do MVP: o mínimo que já vale a pena

### Entra no piloto

**Motorista**
- Aparelho pareado, sem senha.
- Rota do dia baixada (na noite anterior ou no Wi-Fi do depósito); **Começar** e **Terminar**.
- Lista de paradas na ordem; **Navegar**.
- Conferir carga (se o motorista carrega): totais prontos e **Está tudo aqui**; ajuste só na exceção.
- **Entreguei tudo**, **Teve problema** (faltou item e quais, estava fechado, voltar depois, não deu), **Recolheu?** (sim/não).
- **Conferir e receber** com total digitado ou **Faltou item** para clientes com nota; motivo, desconto e total final.
- **Recebi** sobre o total final, quando o cliente paga em dinheiro no ato.
- **Recebi em dinheiro** (ou PIX/boleto, se configurado).
- Observação por etiqueta ou áudio (opcional).
- Funciona offline; sincroniza sozinho; **Ajuda** por WhatsApp.

**Gestor**
- Cadastro de clientes, rotas e pedidos.
- Atribuir rota ao motorista e publicar.
- Mapa ao vivo, progresso, última posição.
- Fechamento do dia: entregas, descontos, notas, dinheiro, pendências e reposições.
- Status do app do motorista (bateria, sync, versão).

### Fica para depois

- Saldos e conferência de embalagens na web — o app envia o previsto ao confirmar **Entreguei tudo**; o acerto fino e a conferência ficam para a fase 2.
- OCR/IA da nota no backoffice, assinatura digital e PDF no app (a conferência básica entra no piloto).
- Histórico e relatórios para o motorista.
- Chat, gamificação, ranking.
- Mapa offline no aparelho.
- Otimização automática de rota.

**Por que cortar isso no piloto:** cada item acima adiciona uma decisão, uma tela ou um erro possível. O piloto precisa provar **adoção**, não completude.

---

## 12. Métricas e piloto

### Métricas de simplicidade

| Métrica | Meta |
|---|---|
| Tempo por parada (mediana) | < 15 s |
| Tempo por parada (90º percentil) | < 30 s |
| Toques no caso comum | ≤ 3 |
| Treinamento inicial | ≤ 5 min |
| Motoristas que fazem a primeira rota sem ajuda | ≥ 90% na primeira; 100% na segunda |
| Paradas no caminho padrão (sem exceção) | > 80% |
| Chamados de suporte | < 1 por motorista/semana |
| Sincronização em até 5 min | > 98% |
| Erro de registro (entrega errada, valor errado) | < 1% |
| Satisfação do motorista (1 pergunta/semana) | ≥ 4/5 |

### Como testar antes de codar

1. **Entrevista e observação (2 dias):** acompanhe 3 motoristas no app atual; anote onde param, o que perguntam, quanto tempo levam.
2. **Protótipo em papel (1 dia):** três telas desenhadas; peça para "entregar" três paradas; observe sem ajudar.
3. **Protótipo clicável (3 dias):** Figma ou HTML simples; teste com 5 motoristas.
4. **Teste do estranho:** alguém que nunca viu o app tenta começar e entregar; se travar, o desenho está errado.
5. **Fatia fina em campo (2 semanas):** 2 motoristas, 2 rotas reais; meça toques, tempo, erros e ajuda.
6. **Piloto (3 semanas):** 5 motoristas; reunião semanal de 10 minutos; ajustes.

**Critério de rollback:** se mais de 20% das paradas exigirem ajuda ou se o tempo médio passar de 30 s, **não expandir**; redesenhar antes.

---

## 13. Trade-offs e riscos

| Decisão simples | O que se perde | Como compensar |
|---|---|---|
| Sem mapa no app | Motorista não vê o traçado | Navegar no Waze/Maps; mapa no painel |
| Sem chegada separada | Menos precisão do horário de chegada | Horário de abertura da parada + geofence no servidor |
| Pagamento pré-configurado | Cliente pode mudar de forma | "Outra forma" escondido; gestor corrige na web |
| Embalagens no previsto | O saldo fica estimado, não exato | **Recolheu?** sim/não; contagem periódica do gestor |
| Sem nota/assinatura no piloto | Menos comprovação imediata | Foto da nota; fase 2 |
| Sem cadastro de cliente pelo motorista | Cliente novo pode atrasar | "Cliente novo" com nome + GPS + foto; gestor completa |
| Aparelho dedicado | Custo por motorista | Menos suporte, menos erro, menos treinamento |

### Riscos

| Risco | Mitigação |
|---|---|
| Motorista esquece de começar/terminar | Lembrete no horário; gestor vê "sem turno"; botão grande |
| Motorista não confia no app | Primeiro dia acompanhado; cartão de bolso; WhatsApp |
| Defaults errados geram retrabalho | Exceção fácil; conferência no fechamento; ajustar cadastro |
| Gestor vira gargalo | Rotas prontas na noite anterior; fallback "rota de ontem" |
| Aparelho quebra/perde | Aparelho reserva; MDM; seguro |
| Bateria acaba | Carregador veicular; alerta no painel |
| Sol/reflexo/luva | Alto contraste, botões grandes, testar em campo |
| Complexidade volta pelas beiradas | Revisão de escopo: "isso é do motorista ou do gestor?" |
| LGPD | Rastrear só no turno; aparelho corporativo; transparência |

### Checklist de simplicidade (por tela)

- [ ] Cabe na mão e alcança com o polegar?
- [ ] Tem **uma** ação principal clara?
- [ ] O caso comum resolve em **até 3 toques**?
- [ ] Funciona **sem internet** sem travar?
- [ ] Dá para usar **sem digitar**?
- [ ] Não tem palavra técnica ("saldo", "sincronizar", "backup")?
- [ ] Se algo falhar, o motorista sabe o que fazer **sem ligar para o gestor**?
- [ ] Um motorista novo entende a tela **sem explicação**?

---

## 14. O que não fazer

- **Não** construir um mini ERP no app do motorista.
- **Não** exigir digitação no caminho principal.
- **Não** pedir login/senha todos os dias.
- **Não** mostrar "sincronizar", "backup", "saldo", "configurações".
- **Não** adicionar chat; use WhatsApp.
- **Não** exigir foto e assinatura em toda entrega.
- **Não** pedir ao motorista para contar telas ou caixas; só sim/não.
- **Não** pedir ao motorista para digitar nome de item, preço ou imposto.
- **Não** cobrar item faltante.
- **Não** exigir modelo por cliente nem pré-preencher o total.
- **Não** perder o motivo da falta: sem ele, não há reposição na próxima entrega.
- **Não** cobrar o total cheio quando há desconto.
- **Não** pedir ao motorista para calcular desconto.
- **Não** deixar o motorista editar preço unitário.
- **Não** confirmar nota divergente no automático.
- **Não** separar chegada, entrega e pagamento em três confirmações.
- **Não** usar botões pequenos, abreviações ou ícones sem texto.
- **Não** treinar em cima de uma interface ruim; conserte a interface.
- **Não** lançar sem teste de campo com motorista real.
- **Não** deixar a necessidade do gestor ditar a tela do motorista.
- **Não** automarcar entrega por geofence.
- **Não** esconder o rastreamento; o motorista precisa saber que está sendo acompanhado no turno.

---

## 15. Impacto no prazo e no custo

A simplificação **não é só cosmética**; ela muda o escopo:

| Item | Sem simplificação | Com simplificação |
|---|---|---|
| Telas do motorista | Quatro abas + dezenas de diálogos | 3 telas + 2 folhas de exceção |
| Treinamento | Manual + acompanhamento | 5 min + cartão + vídeo |
| Suporte | Alto (backup, sync, configurações) | Baixo (Ajuda + status no painel) |
| Escopo do piloto | Paridade completa | Tracking + entrega + dinheiro |
| Prazo do piloto | 7–10 semanas | 5–7 semanas (escopo reduzido) |
| Risco de adoção | Alto | Baixo |

O backend e o painel web continuam sendo a maior parte do trabalho. A simplificação **não elimina** essa complexidade; ela a **move para quem tem tempo e contexto** — o gestor.

---

## 16. Próximos passos

1. **Ouvir 3 motoristas** e observar o app atual por uma manhã (2 dias).
2. **Desenhar as três telas em papel** e testar com 5 motoristas (3 dias).
3. **Fechar o escopo do piloto**: tracking + entrega + dinheiro; embalagens/notas na fase 2 (1 semana).
4. **Construir a fatia fina**: Começar → 3 paradas → Terminar, com sync e offline (2–3 semanas).
5. **Piloto com 5 motoristas** e medir as métricas acima (3 semanas).

Se quiser, o próximo artefato pode ser o **protótipo navegável das três telas** (HTML/Figma) ou o **backlog do piloto** com critérios de aceite por tela. O protótipo é barato e responde à pergunta mais importante: **o motorista consegue usar sem explicação?**
