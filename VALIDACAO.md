# Validação da versão 0.19

12/11/2026. Compilação Android aprovada com Gradle 8.9, AGP 8.7.3, JDK 17, SDK 35 e Android mínimo 8.

**36 testes automatizados aprovados**, sem falhas nem testes ignorados:

- 5 matemática de embalagens (`ContainersTest`): 8 telas de 25 = 200 pães, 8 telas de 30 = 240 pães, 16 telas = 440 pães; caixa nunca vira pão; saldo = inicial + deixadas − recolhidas + ajustes; sobra = carregado − entregue; aviso de divergência (“faltam 2”, “sobram 3”); validação de tipo, movimentação e situação.
- 4 regras do GPS: precisão, validade temporal, ruído e saltos.
- 11 SQLite e movimentações: backup e restauração, rollback, reordenação, reuso sem copiar pagamento, histórico do cliente, validação → conferência → substituição, anotação de visita, **saldo de telas de 25 com recolhimento parcial**, **dois toques no confirmar não duplicam**, saldo inicial + conferência com divergência, rota habitual → itinerário do dia sem copiar pagamentos, e backup v3 restaurado na versão v4.
- 7 pagamentos: salvamento, preservação do horário, boleto pendente, correção, backup antigo, migração v1→v2→v3→v4 do banco, validação de método e limpeza dos campos na próxima visita.
- 5 links: coordenadas, sequência, limite explícito de paradas e navegação Google Maps/Waze.
- 2 PDF: relatório individual e relatório extenso multipágina.
- 2 aberturas do aplicativo: sem GPS autorizado e sem dados; e em modo paisagem.

## O que esta compilação acrescenta

- **Banco v4**: tabelas `routes` (rota habitual), `route_clients` (sequência e pedido habitual por cliente) e `movements` (movimentações de embalagens), mais as colunas `stops.invoice`, `stops.status` e `trips.route`. O banco é migrado no aparelho sem perder dados.
- **Movimentações com histórico**: `opening` (saldo inicial), `loaded` (carregado no veículo), `left` (deixado no cliente), `collected` (recolhido), `counted` (conferência física) e `adjust` (ajuste com motivo). O saldo é **calculado** a partir dessas linhas, nunca guardado como número solto: é isso que impede somar a mesma tela duas vezes e permite corrigir sem apagar histórico.
- **Backup v4** incluindo os novos dados; restauração aceita v1, v2, v3 e v4.
- **Carga, atendimento, saldos, retornos e resumos** conforme descrito no README.

## O que ainda não está implementado

- **Seleção do que entra no PDF** (observações, embalagens, notas fiscais): o PDF continua com os campos fixos de cliente/itinerário. As movimentações aparecem nas telas e nos resumos, ainda não no PDF.
- **“Ficaram em uso”** como contagem estruturada com data (“2 telas de 25 com pães”): hoje cabe na observação da visita, sem gerar movimentação — que é o comportamento correto — mas ainda não há um campo próprio com data e apresentação como “última informação conhecida”.
- **Motivo separado para “não realizada”**: a situação é registrada e o motivo pode ser escrito na observação, sem campo dedicado.
- **Cancelar uma movimentação isolada**: confirmar a visita de novo substitui os movimentos daquela visita (sem duplicar); conferências e ajustes são corrigidos por uma nova conferência, não por exclusão direta.

## Verificações fora do aparelho

- SQLite real confirmou colunas, ordem do histórico do cliente (_ORDER BY_) e a migração de banco v1 → v4.
- Testes confirmam que a quantidade ajustada na saída do dia **não** altera o pedido habitual da rota, que a segunda confirmação da mesma parada não duplica movimentações e que um cliente sem nenhuma movimentação aparece como **a conferir** (não como zero).
- Android Lint: **0 erros e 9 avisos** — 2 de versão de dependência, 3 sobre métodos TLS vazios de `org.bouncycastle` (dependência, não usada pelo código) e 4 de texto fixo em `setText` (SetTextI18n). A interface é em português.

APK de teste assinado (`versionCode 4`, `versionName 0.4.0`, rótulo `SaintDeni Rotas 0.4`), com a mesma chave das compilações anteriores: instala por cima, sem desinstalar e sem perder os dados.

## Falta confirmar no celular

1. Iniciar as três rotas habituais do dia (confeitaria, pães • Mauá, pães • Ribeirão Pires) e conferir se a carga prevista bate com o que vai no veículo.
2. Atender um cliente com **Entreguei tudo**, outro com entrega parcial e outro recolhendo mais telas do que entregou: conferir os saldos na ficha do cliente.
3. Recolher telas de 25 e de 30 na mesma visita e confirmar que os saldos ficam separados.
4. Cliente fechado → **Retornos** → voltar depois e atender: conferir que a entrega anterior não foi duplicada.
5. Finalizar o dia e comparar o **Resumo do dia** com a carga que sobrou no veículo.
6. Restaurar o backup v4 e, se tiver um backup antigo, restaurar também o v2/v3.

## Limites da validação

Ainda depende de aparelho real: consumo de bateria em um dia de entregas, comportamento com a tela apagada, GPS em ruas estreitas (a precisão pode não distinguir dois clientes vizinhos — por isso a confirmação é sempre pedida e o app não promete identificação exata), abertura das versões instaladas de Google Maps/Waze e o envio efetivo pelo WhatsApp. Nenhuma mensagem foi enviada durante o desenvolvimento.

O mapa interno não fornece voz ou trânsito em tempo real. O serviço público OSRM pode ficar indisponível. Google Maps recebe trechos escolhidos de até 4 clientes; Waze recebe um destino por vez. Entregas e pagamentos precisam ser marcados no app.

## Simplificação da versão 0.5

A versão 0.4 tinha, na tela inicial, 9 botões e, em cada parada, 6 botões. A 0.5 reduz isso:

- **Tela inicial**: mostra o estado da saída e uma ação grande. Com saída aberta: **Atender clientes • 3 de 20 feitos**, **Mapa**, **Finalizar saída**, **Carga do dia** e **Retornos (n)**. Sem saída aberta: **Começar uma saída**, **Usar uma rota habitual** e **Mapa**. Backup, histórico, anotações, configurações e sair ficam em **Mais**.
- **Mapa**: **Cheguei** virou o botão grande; navegação, minha posição, cadastrar cliente e finalizar ficam em **Mais**.
- **Parada**: um botão **Atender** (ou **Corrigir**) e um **Mais opções** (ficha, PDF, situação, pagamento, remover). Reordenar, PDF, resumo e cálculo da rota saíram da lista e foram para **Outras ações**.
- **Tela de atendimento**: os contadores já vêm preenchidos com o pedido habitual, então **Confirmar** resolve o caso normal em um toque. "Entreguei tudo" deixou de ser um passo separado, e a entrega é marcada como **parcial** sozinha quando falta produto. Menos campos de texto e nenhuma seção de pagamento no caminho principal.
## Novidades da versão 0.6

**Lista de clientes por nome.** Em `Clientes → Colar lista de nomes` (e na tela inicial, `Colar lista de clientes`) você digita ou cola um nome por linha, separado por vírgula ou ponto e vírgula. Cada nome vira uma parada da saída; nomes já cadastrados são reaproveitados, sem duplicar cliente.

**Ordem por proximidade, sem trânsito.** `Outras ações → Ordenar por proximidade` reordena as paradas pelo caminho mais curto em linha reta (Haversine), a partir da sua posição atual: vizinho mais próximo seguido de 2-opt, determinístico. Mostra a distância estimada. Não consulta nenhum serviço externo, não usa trânsito e não considera sentido das ruas — é uma ordem de trabalho, não uma rota navegável.

**Embalagens por saída.** `Outras ações → Embalagens desta saída` escolhe quais tipos aquela saída controla. Rota de confeitaria: só `Caixas`. Sem as telas marcadas, os contadores de telas de 25 e de 30 desaparecem da tela de atendimento. Fica no banco (`trips.containers`, `routes.containers`) e no backup.

**Observações em dois lugares.** `Mais opções → Editar observação` edita só o texto da visita, sem tocar em entrega nem pagamento. `Situação do cliente` registra voltar depois / não realizada / cliente fechado e tem `Observação` para o motivo.

**Aba Clientes mais curta.** Cada cliente mostra nome, endereço (se houver) e dois botões: `Adicionar à saída` e `Ficha`. Saiu a linha de ajuda repetida em todos os cartões.

**Banco v5** com `trips.containers` e `routes.containers`; a migração acrescenta a coluna só quando ela não existe, então bancos das versões 0.4 e 0.5 (v4) e da 0.6 sobem sem erro. Backup v5; restauração aceita v1 a v5.

### Testes
41 testes, 0 falhas. Novos (`RoutePlannerTest`): caminho encontrado nunca é pior que a ordem original, resultado determinístico, entrada não é alterada, casos vazios e de um ponto, distância simétrica e ponto de partida (mais ao norte) quando não há GPS.

### Engenharia reversa do Spoke
Não foi feita: não há APK do Spoke no computador (só `rota-em-maos-*.apk` e `groovix-debug.apk` em Downloads) e as ferramentas REA não estão registradas nesta sessão. Sem o binário não há o que inspecionar; as declarações sobre o Spoke aqui são escolha de projeto, não medição. Se você enviar o APK, é possível abrir e comparar a lógica de ordenação.
## Endereço completo a partir de latitude e longitude (0.7)

O banco ganhou `clients.address` (v6). A ordem de preenchimento é: `address` salvo; se estiver vazio, mostra o que está em `note` (o campo livre "Endereço / portão / observações"). Nada é sobrescrito.

- **Buscar endereço pelo GPS** (ficha do cliente) consulta a coordenada e grava em `clients.address`.
- **Preencher endereços pelo GPS** (menu *Mais*) percorre os clientes que têm coordenada e ainda estão sem `address`, com intervalo de 1,1 s entre consultas.
- **Sem internet**: o endereço já salvo continua aparecendo no cartão, na ficha, no atendimento e no PDF. A consulta apenas avisa que não conseguiu.

Duas fontes, nesta ordem:
1. `Geocoder` do Android (o que o aparelho tiver configurado).
2. `Nominatim` do OpenStreetMap (`/reverse`, `format=jsonv2`, `addressdetails=1`, `accept-language=pt-BR`), com User-Agent próprio e limite de 256 KB de resposta. Uma consulta por chamada.

Formatação: `Rua das Flores, 123 · Centro · Santo André/SP`. Peças vazias são omitidas, bairro igual à rua não se repete e o estado só entra quando é sigla de duas letras. Tudo isso é testado em `GeocodeTest` (4 testes, sem rede).

### Por que não usar só o Geocoder
Em aparelhos sem serviço de localização do Google o `Geocoder` pode estar ausente ou devolver vazio; o Nominatim cobre esse caso. Nenhuma das duas opções envia seus dados para um servidor seu: a consulta vai direto ao provedor, com a coordenada do cliente.

### Testes
45 testes, 0 falhas. Novos: 4 de formação do endereço.
## Relatório do dia e horário de chegada (0.8)

**Formato igual ao modelo.** `Relatório do dia (PDF)` (Histórico) e `Relatório do dia em PDF` (Mais) geram um único PDF com todas as saídas do dia, no layout do `Roteiro_18-11_Relatorio_Compacto.pdf`:

- Cabeçalho `SAINTDENI ROTAS` e `RELATÓRIO CONSOLIDADO DE ENTREGAS   dd/MM/yyyy`.
- Uma seção por saída, com o nome em maiúsculas e `dd/MM/yyyy   Saída HH:mm`.
- Clientes numerados dentro de cada saída, em cartão com borda, contendo `Chegada`, `Entrega`, `Pagamento`, `Observação do cliente` e `Observação desta entrega`.
- Rodapé com `SaintDeni Rotas <data>` e `Página N` em todas as páginas.

**Horário de chegada por cliente.** Era o problema dos PDFs antigos, que mostravam só um horário (o `Gerado em`). Agora cada cliente traz `Chegada: HH:mm`, vindo de `stops.stopped_at`, gravado quando a entrega é registrada. Quando a visita não foi registrada aparece `—`. O relatório por itinerário também passou a mostrar `Chegada`.

**Observação fecha a entrega.** Ao salvar a observação de uma visita (`Anotação da visita`), o app grava o horário (`stopped_at`), marca a entrega como concluída (`delivered` e `status='done'`) e na sequência pergunta a forma de pagamento (Dinheiro/PIX/Boleto) e se já recebeu. Quem não quiser responder usa `Pular` — a entrega continua concluída.

### Testes
47 testes, 0 falhas. Novos em `DeliveryPdfTest`: relatório do dia com duas seções e horários de chegada; relatório por itinerário contendo `Chegada:`.

Amostra gerada pelo próprio app: `amostra-relatorio-dia.pdf` em Downloads, para comparar com o modelo.
## Formato do modelo e aviso na fábrica (0.9)

**PDF no formato de `pdf/DOC-20261119-*.pdf`.** O layout foi refeito seguindo os operadores do próprio modelo:

- Cabeçalho: `SAINTDENI ROTAS` (16 pt negrito) e `Relatório consolidado de entregas • <escopo> • <data>` (9 pt cinza).
- Cartão do cliente: faixa cinza `#F1F1F1` de 18 pt com `1. Nome` (11 pt negrito) e, à direita, `Pago` (verde) ou `Pendente` (cinza) seguido de `• Dinheiro/PIX/Boleto/Não informada`.
- Linhas: `Entrega: concluída às HH:mm`, `Obs. do cliente: …`, `Obs. da entrega: …` (9,5 pt, rótulo em negrito, quebra automática dentro do cartão).
- Rodapé em todas as páginas: `SaintDeni Rotas • Relatório consolidado de entregas • <data>` e `Página N`.
- Quando a chegada (`stopped_at`) difere em mais de um minuto da entrega, a mesma linha mostra `Chegada: HH:mm` — sem mudar o formato quando não há diferença.
- Relatório do dia: cabeçalho uma vez, depois uma seção por saída (`CONFEITARIA`, `1ª SAÍDA — MASSAS`) com `dd/MM/yyyy   Saída HH:mm` e os cartões numerados de 1 em cada saída.

**Ao finalizar o roteiro** o app pergunta: `Relatório do dia • todas as saídas (PDF)` ou `Somente esta saída (PDF)`; nos dois casos abre o compartilhamento com o arquivo pronto.

**Na fábrica.** O cliente marcado como ponto de partida (na ficha: `Marcar como ponto de partida`) é detectado pelo GPS a até 150 m. Parado ali, o app mostra `Ponto de partida` com o endereço e:

- Sem roteiro aberto: `Iniciar roteiro` → lista as rotas habituais (Confeitaria, 1ª Massa, 2ª Massa) para começar.
- Com roteiro aberto: `Finalizar e exportar PDF` (ou `Continuar a rota`).

Sem marcação manual, o app procura um cliente cujo nome contenha “fábrica” ou cujo endereço contenha “José Moreira”. O aviso aparece uma vez por saída, sem repetir a cada ponto de GPS.

### Testes
47 testes, 0 falhas. `DeliveryPdfTest` cobre o relatório do dia em duas seções, os rótulos `Obs. do cliente` / `Obs. da entrega`, e a presença de `Chegada:` quando os horários diferem.

Amostras geradas pelo app: `amostra-relatorio-dia.pdf` e `amostra-relatorio-cliente.pdf`.
## Teste do fim do roteiro (0.9.2)

`FinishRouteReportTest` percorre o caminho real, sem simular o PDF:

1. Monta uma saída **Confeitaria** com três clientes: Medalhão (PIX, pago, chegada 3 min antes da entrega), Dona Lurdes (Dinheiro, pendente) e Boa Sorte (forma não informada), cada um com sua observação de entrega.
2. Abre a `MainActivity` e chama `finishTrip()` como o botão do app faz.
3. Clica em **Finalizar** no diálogo de confirmação.
4. Verifica que a saída passou para `done`.
5. Confere o diálogo seguinte: título `Percurso finalizado!` e duas opções (`Relatório do dia • todas as saídas (PDF)` e `Somente esta saída (PDF)`).
6. Escolhe a primeira e espera o arquivo aparecer em `cache/reports`.
7. Abre o PDF gerado e confere o texto: os três nomes numerados (`1. Medalhão`, `2. Dona Lurdes`, `3. Boa Sorte`), uma seção `CONFEITARIA`, `Pago` e `Pendente`, `PIX` e `Dinheiro`, `Obs. do cliente:`, `Obs. da entrega:` e `Chegada:` (presente porque a chegada difere da entrega em mais de um minuto).
8. Confere que o app abriu o seletor de compartilhamento (`ACTION_CHOOSER` com `EXTRA_INTENT`) — é o que permite mandar no WhatsApp.

Total: **48 testes, 0 falhas**. Também removi um botão `Compartilhar PDF` duplicado que sobrou no diálogo de fim de roteiro (o diálogo usa lista de opções, então ele aparecia sem efeito).
## Precisão do GPS (0.10)

**Por que caía.** O app usava só o provedor `gps`. Em galpão, rua estreita ou embaixo de telhado o fix de GPS desaparece; sem nenhum outro provedor, o mapa congelava, a sugestão de cliente parava e o botão `Cheguei` respondia “aguardando localização precisa”. Contribuíam três filtros:

1. `TrackRules.fresh` exigia precisão de até 60 m — fixes de 60 a 150 m, comuns em cidade, eram jogados fora.
2. A tela usava o mesmo filtro do rastro, então qualquer fix pior que 60 m sumia da interface.
3. `onProviderEnabled` não re-registrava nada: quando o GPS era desligado e religado (economia de bateria), o app ficava sem atualizações.

**O que mudou.**

- Registro em `gps`, `network` e `passive` (quem existir), com `minDistance` de 5 m no GPS e 10 m na rede; a rede é reserva, não substitui o GPS.
- Três regras separadas: `fresh` (rastro de GPS, 60 m/1 min), `usable` (tela: até 500 m/3 min, inclui rede) e `recordable` (GPS estrito; rede só com até 100 m, para não sujar o traçado).
- `getLastKnownLocation` preenche o mapa na abertura, antes do primeiro fix novo.
- `onProviderEnabled` volta a registrar as atualizações, no app e no serviço.
- Status mostra a fonte: `GPS ativo` ou `Rede (GPS sem sinal)` com a precisão em metros.

### Testes
51 testes, 0 falhas. `TrackRulesTest` passou de 4 para 7: `usable` aceita rede até 500 m e rejeita fix velho; `recordable` mantém o rastro limpo (GPS até 60 m, rede até 100 m) e rejeita rede de 150 m; nomes de provedor reconhecidos.

### O que ainda depende do aparelho
O ganho real precisa ser medido na rua: a rede dá posições de 30 a 300 m, o que basta para o mapa e para sugerir o cliente no raio de 100 m, mas não para registrar o rastro com precisão. Se a queda acontece com a **tela apagada**, a causa é outra — o serviço em background é encerrado pelo Android (decisão de bateria da versão 0.3) — e a solução é voltar ao serviço em primeiro plano com notificação.
### Decisão sobre o botão Iniciar/retomar

Mantido manual (opção C, 20/11/2026): a gravação do rastro só começa quando você toca em **Iniciar / retomar** e para quando toca em **Pausar GPS** ou finaliza a saída. Não há início automático ao abrir um itinerário.
## Editar e excluir no histórico (0.11)

**Histórico → cada saída** ganhou dois botões: `Renomear` e `Excluir`.

- `Renomear` abre um campo com o nome atual; nome vazio é recusado.
- `Excluir` pede confirmação e apaga o rastro (`points`), as paradas (`stops`), as movimentações (`movements`) e a própria saída, numa transação. Se for a saída aberta, a gravação é parada antes. Os clientes cadastrados **não** são apagados.

**Rotas habituais** ganharam uma tela própria (`Histórico → Rotas habituais`, também em `Mais`): lista cada modelo com a quantidade de clientes e os botões `Iniciar`, `Renomear` e `Excluir rota`.

- `Renomear` recusa nome repetido (o nome da rota é único).
- `Excluir rota` apaga o modelo e a lista de clientes dele; as saídas já feitas continuam no histórico (a coluna `trips.route` das saídas antigas vira 0).

### Testes
54 testes, 0 falhas. Novos em `StoreTest`: renomear e excluir saída apagando rastro/paradas/movimentações e preservando o cliente; renomear e excluir rota habitual preservando o histórico; recusa de nome vazio e de nome repetido.
## Conferência de nota fiscal (0.12)

O que entrou, e o que **não** entrou.

**Entrou** — o fluxo de conferência de verdade, no lugar da conta à mão:

1. **Itens da nota** — `Conferir nota fiscal` (em `Mais opções` da parada). Você cola ou digita as linhas no formato `Produto;quantidade;preço` (também aceita `Produto 10 12,50` e `10 x 12,50 Produto`) e digita o número da nota.
2. **Tela de conferência** — cada item mostra `faturado N x preço` e um contador `−`/`+`/digitação para o que foi entregue. O rodapé recalcula na hora: `Faturado • Entregue • Diferença`.
3. **Assinatura** — área para o cliente assinar com o dedo; a imagem vira PNG e entra no comprovante, com data e hora.
4. **Comprovante em PDF** — cabeçalho, cliente, número da nota, tabela `ITEM / FATURADO / ENTREGUE / VALOR`, totais `Faturado`, `Entregue` e `Diferença` (destacada quando falta algo), imagem da assinatura e o aviso de que não tem valor fiscal. Sai pelo seletor de compartilhamento.
5. **Banco v7** — tabelas `invoices` e `invoice_items`, incluídas no backup (aceita v1 a v7).

**Não entrou — a foto da nota (OCR).** O projeto não usa Google Play Services e funciona sem internet; OCR de nota impressa é justamente a parte que erra mais (fonte pequena, papel amassado, coluna torta, produto repetido). Adicionar ML Kit significa dependência nova e, na prática, uma revisão manual item por item de qualquer forma. Se quiser, o caminho com menos risco é importar CSV/JSON do ERP; a foto entra depois, como pré-preenchimento com revisão obrigatória.

### Testes
65 testes, 0 falhas. Novos:

- `InvoiceParserTest` (6): leitura nos três formatos, preço com milhar e vírgula, linhas ilegíveis ignoradas, total e valor a pagar com entrega parcial.
- `InvoiceStoreTest` (3): salvar/reabrir a nota do mesmo cliente substituindo itens, ajustar entregue, assinatura e data, e nota sobrevivendo a backup/restauração.
- `InvoicePdfTest` (2): comprovante com totais e diferença, e comprovante sem assinatura.

Amostra: `amostra-conferencia-nota.pdf`.
## Foto da nota com a API Gemini (0.13)

Entrou o caminho online que você pediu, com uma regra de ouro: **a IA pré-preenche, você confirma**. O texto lido cai no mesmo campo da conferência, que você revisa antes de carregar — nenhum item entra no comprovante sem passar pelo parser e pela sua revisão.

**Como usar**
1. `Configurações → Foto da nota (IA Gemini) • chave` → cole a chave da API (fica nas preferências do aparelho, **não** vai no backup).
2. `Configurações → Modelo do Gemini` se quiser trocar o padrão (`gemini-2.5-flash`).
3. Na parada: `Mais opções → Conferir nota fiscal → Foto da nota (IA)` → tira a foto.
4. A foto é reduzida para até 1400 px em JPEG antes de subir; a resposta vem em JSON (modelo → `responseSchema`, `temperature 0`).
5. O app abre de novo a tela de itens com as linhas `Produto;quantidade;preço` já preenchidas; revise, ajuste e toque em `Carregar itens`.

**O que está garantido no código**
- Erro da API vira mensagem legível (`Gemini respondeu 400 • API key not valid`), não tela em branco.
- Item sem descrição, sem quantidade ou sem preço é descartado; resposta vazia não gera conferência.
- Aceita resposta em bloco de código (```json … ```), que é o que a IA às vezes devolve.
- Sem chave configurada, o app explica onde configurar em vez de falhar.

**Custo e privacidade**: a foto da nota sai do aparelho e vai para o Google. Não há chave embutida no APK — quem usa precisa colar a própria chave.

### Testes
72 testes, 0 falhas. Novos em `InvoiceAiTest` (7): leitura do JSON estruturado, resposta em bloco de código, descarte de linhas inválidas, imagem sem itens, erro da API, texto gerado pronto para colar (e de volta pelo parser), e o corpo da requisição exigindo JSON e carregando a imagem.

**Não testado**: a chamada real ao Gemini (sem chave aqui) e a câmera no aparelho. O primeiro teste de verdade é tirar uma foto de uma nota sua.
## LGPD e a foto da nota (0.13.1)

Você está certo: enviar a foto para o Gemini é **tratamento de dado pessoal por terceiro** e cai na LGPD (Lei 13.709/2018). A nota impressa costuma trazer nome/razão social, endereço, produtos e valores do cliente; a foto é o dado, e o Google passa a ser operador desse tratamento, com transferência internacional (art. 33).

O que dá para fazer no aplicativo (e foi feito):

- **Consentimento explícito e específico antes do primeiro envio**, dizendo o que sai, para quem, por quê, e que a alternativa manual existe. Sem autorizar, nada é enviado. Base legal indicada: art. 7º, I (consentimento).
- **Desligar a leitura por IA** em `Configurações → Privacidade da leitura por IA`, com opção de **apagar o consentimento** (o próximo envio pede autorização de novo).
- **Minimização**: a foto vai reduzida a 1400 px, e apenas quando você toca no botão daquela conferência. Não há envio em lote nem em segundo plano.
- **Retenção**: a foto original é apagada do aparelho logo após a leitura.
- **Transparência no aparelho**: a chave da API fica só nas preferências locais e não entra no backup exportado.

O que continua sendo sua responsabilidade, e o app não resolve:

1. **Informar o cliente** de que a nota é lida por um serviço de IA (aviso no balcão/contrato), quando a nota identificar pessoa natural.
2. **Escolher a conta certa**: no nível gratuito o Google pode usar o conteúdo para melhorar modelos; em conta paga, não. Isso muda a avaliação de risco.
3. **Definir retenção e descarte** do que fica no seu aparelho: o backup JSON contém notas, valores e localizações — dado pessoal também.
4. **Registro de operações** (art. 37) se a escala crescer.

Resumo prático: consentimento + opção de desligar + apagar a foto já reduzem bastante a exposição; o que sobra é contratual e de comunicação com o cliente. Não sou advogado — para o seu caso concreto vale uma consulta rápida.

### Testes
72 testes, 0 falhas (o fluxo de consentimento é de interface; não tem teste automatizado).
## Importação de backup antigo (0.13.2)

**O erro**: `No value for invoices` ao restaurar o `rota-em-maos-backup-19-11.json`.

**Causa**: o arquivo é da versão 6 e não tem as tabelas `invoices`/`invoice_items` (criadas na v7). A conversão que preenche tabelas ausentes com lista vazia estava dentro do bloco `if(version<5)`, então nunca rodava para arquivos v5 e v6. O `validated` então chamava `getJSONArray("invoices")` e estourava.

**Correção**: a lista de tabelas que podem faltar (`routes`, `route_clients`, `movements`, `invoices`, `invoice_items`) é completada com `[]` logo depois da checagem de versão, antes de qualquer validação. Arquivo antigo passa a importar sem erro; tabela ausente nunca vira exceção.

**Verificado com o seu arquivo**: `rota-em-maos-backup-19-11.json` foi restaurado no teste com **27 clientes, 16 percursos, 98 paradas e 3 movimentações**, exatamente o conteúdo do arquivo, e sem nenhuma nota fiscal (não existia na v6). O teste era temporário e foi removido; o caso ficou coberto por um teste sintético de backup v6 sem as tabelas de nota (`versionSixBackupWithoutInvoiceTablesStillRestores`).

73 testes, 0 falhas.
## Iniciar roteiro em um toque, com sentido (0.14)

A tela inicial deixou de ter um seletor genérico e passou a mostrar **um botão grande por rota habitual**, com o nome que você deu ao modelo:

- `Iniciar roteiro Confeitaria`
- `Iniciar roteiro 1ª Massa`
- `Iniciar roteiro 2ª Massa`

Ao tocar, uma pergunta com duas opções define a ordem das paradas:

- **Fábrica → última parada** — segue a sequência gravada na rota habitual;
- **Última parada → fábrica** — inverte a sequência, começando pelo último cliente.

Depois de criar, o app mostra no aviso o primeiro e o último cliente da saída (`Roteiro “Massas” criado • Tarcisio → Fábrica`), para você confirmar o sentido sem abrir a lista.

Também corrigi o caminho de `Iniciar rota habitual` (Histórico e Rotas habituais), que agora passa pela mesma pergunta de sentido.

**Sem rota cadastrada** a tela inicial continua com `Começar uma saída`; com rota, ficam `Nova saída em branco` e `Colar nomes` como opções secundárias.

### Testes
74 testes, 0 falhas. Novo em `StoreTest`: iniciar pela fábrica mantém a ordem, iniciar pela última inverte, e `tripEnds` devolve primeiro e último cliente.
## Produtos das notas e conferência no relatório (0.15)

**Catálogo de produtos automático.** Toda descrição lida na nota (pela IA ou digitada) entra em `products` — tabela nova na v8. A comparação ignora acento e maiúscula: `Pão francês`, `PÃO FRANCÊS` e `pao frances` são o mesmo produto. O catálogo aparece em **Mais → Produtos das notas** e vai no backup (v8, aceita v1 a v8).

**Conferência fica registrada.** Ao tocar em `Assinar e gerar PDF`, a nota é marcada com data e hora de conferência (`invoices.conference_at`). A partir daí o cliente carrega o resumo:

- `Conferência: 2 itens a menos • R$ 25,00 a menos`, ou
- `Conferência: tudo entregue`.

Esse resumo entra no **relatório do dia** e no **relatório da saída**, ao lado de `Entrega` e `Pagamento`, em laranja quando há falta. Era o elo que faltava entre a conferência do cliente e o PDF final.

**Leitura da nota: erro explicado.** Quando a leitura falha, aparece um diálogo com a mensagem real da API (chave inválida, modelo inexistente, cota, rede) e três saídas: `Tentar outra foto`, `Digitar itens` e `Ver chave da API`. Antes a mensagem era só um aviso passageiro.

**Sobre "não funcionou"**: como não tenho o aparelho nem sua chave, o que consigo garantir é que o erro agora é legível. As causas mais comuns, na ordem: chave não configurada; modelo do Gemini inexistente na sua conta (`gemini-2.5-flash` pode não estar liberada — troque em `Configurações → Modelo do Gemini`); cota gratuita esgotada; câmera devolvendo arquivo vazio. A mensagem do diálogo diz qual foi.

### Testes
77 testes, 0 falhas. Novos: produtos de duas notas sem duplicar por maiúscula, resumo da conferência contando itens e valor em falta, e catálogo sobrevivendo a backup/restauração.
## Início do roteiro a partir da fábrica (0.16)

A pergunta do início ficou com três opções, e a fábrica é sempre o ponto de partida:

- **Fábrica → mais perto** — ordena os clientes por proximidade a partir da fábrica (vizinho mais próximo + 2-opt).
- **Fábrica → mais longe** — começa pelo cliente mais distante da fábrica e vai voltando.
- **Começar por um cliente** — lista os clientes da rota; o escolhido vira o ponto de partida e o resto é ordenado a partir dele.

O ponto da fábrica vem do cliente marcado como ponto de partida (`Ficha do cliente → Marcar como ponto de partida`); sem marcação, o app usa a sua posição atual. O aviso depois de criar mostra as pontas (`Roteiro “Massas” • Tarcisio → Fábrica`).

A ordem vale só para aquela saída: o modelo da rota não muda, e `Outras ações → Ordenar por proximidade` continua disponível.

### Testes
78 testes, 0 falhas. Novo: `setStopOrder` grava a ordem escolhida e `tripEnds` devolve as pontas.
## Finalizar sozinho ao chegar na fábrica (0.17)

O aviso da fábrica existia, mas só disparava com a aba **Mapa** aberta — na prática quase nunca aparecia. Agora a checagem roda em **qualquer aba** enquanto o app está na frente e o GPS está ativo.

Com roteiro aberto, ao chegar a até 150 m do cliente marcado como fábrica aparece:

**Chegou na fábrica • Confeitaria**
> Você está na Fábrica (42 m) • Avenida José Moreira 196
> Roteiro “Confeitaria”: 10 de 10 clientes atendidos.
> Finalizar este roteiro?

- **Finalizar e exportar PDF** — encerra a saída na hora e abre a escolha do relatório (do dia ou só desta saída), sem passar pela confirmação do mapa.
- **Continuar o roteiro** — fecha e não pergunta de novo nesta saída.

Se houver pendentes, a mensagem mostra `• 3 pendente(s)` em vez de esconder. Sem roteiro aberto, o mesmo ponto oferece `Iniciar roteiro`.

O aviso aparece **uma vez por saída** (a chave é o número da saída), então não fica repetindo se você ficar parado ali.

### Limites
- Precisa do GPS ativo: sem tocar em `Iniciar` na gravação, a checagem usa a posição do mapa, que só atualiza com o app aberto.
- Raio de 150 m; se a fábrica ficar em galpão com GPS ruim, aumente a marcação de onde o fix costuma chegar — me diga o valor que preferir.
- A pergunta é uma decisão sua: nada é finalizado sem toque.
## Reordenar o que falta (0.18)

Botão `Reordenar daqui` na tela de Entregas e em `Outras ações`: as paradas **já atendidas ficam no começo** (na ordem em que foram feitas) e só as **pendentes** são reordenadas pelo caminho mais curto a partir da sua posição atual. O aviso diz quantas foram reordenadas e qual é a próxima.

Reusa o otimizador já testado (vizinho mais próximo + 2-opt) e a gravação de ordem por posição (`setStopOrder`). Não altera o modelo da rota habitual.

Cinco mudanças, nenhuma função removida.

**1. Tamanho da letra.** `Configurações → Tamanho da letra` (também em Mais): Normal / Grande (+15%) / Muito grande (+30%). Aplicado por `Configuration.fontScale`, então escala **toda** a interface de uma vez, sem tocar em cada `setTextSize`. A escolha fica no aparelho.

**3. Menu inferior com 3 itens.** Era `Mapa · Clientes · Entregas · Histórico` em 11 sp. Agora `Mapa · Entregas · Mais` em 15 sp e 60 dp de altura. Clientes e Histórico continuam existindo, dentro de Mais.

**4. Faixa de estado.** Cada cliente mostra uma faixa colorida com uma palavra grande em vez de uma linha cinza pequena: `PENDENTE` (cinza), `ENTREGUE • 22/11 09:14` (verde), `CLIENTE FECHADO`/`ENTREGA PARCIAL`/`VOLTAR DEPOIS` (laranja). O nome do cliente subiu para 20 sp.

**5. Som e vibração ao confirmar.** Ao confirmar a entrega, o app vibra 70 ms e toca um tique curto. Permissão `VIBRATE` adicionada ao manifesto. Serve para quem confirma sem olhar a tela.

**7. Ajuda em 3 passos.** `Mais → Como usar`: Iniciar / Atender / Terminar, em texto 18 sp.

### Testes
78 testes, 0 falhas. Estas cinco mudanças são de interface: compilam e o app abre nos testes de `MainActivityTest`, mas o efeito visual (tamanho, faixa, som) só se confirma no aparelho.
## Desfazer entrega (0.20)

Ao confirmar uma entrega, aparece uma janela com **Desfazer** por 5 segundos (fecha sozinha). Desfazer devolve a parada ao estado anterior e **estorna as embalagens**: `stops.delivered`, `status`, `invoice`, `stopped_at`, `delivery_note` e os campos de pagamento voltam ao que eram, e as movimentações `left`/`collected`/`loaded` daquela visita são apagadas — as anteriores, se existiam, são regravadas.

Fluxo interno: `Store.visitState(trip, client)` fotografa a parada e as movimentações **antes** de gravar; `Store.undoVisit(trip, client, estado)` restaura tudo dentro de uma transação. Se você confirmar a mesma parada duas vezes, desfazer volta para a entrega anterior, não para vazio.

### Testes
80 testes, 0 falhas. Novos em `InvoiceStoreTest`: desfazer devolve a parada a pendente, zera a entrega, limpa observação/nota e estorna o saldo das embalagens (volta a "a conferir"); e desfazer duas confirmações retorna ao primeiro registro, com o saldo de 3 telas.
