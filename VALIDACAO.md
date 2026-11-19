# Validação da versão 0.7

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

APK de teste assinado (`versionCode 4`, `versionName 0.4.0`, rótulo `Rota em Mãos 0.4`), com a mesma chave das compilações anteriores: instala por cima, sem desinstalar e sem perder os dados.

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