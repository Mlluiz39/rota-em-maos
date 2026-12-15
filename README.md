# SaintDeni Rotas 0.27.0 — rotas, catálogo, clientes e relatórios

Aplicativo de rotas e entregas: cadastro de clientes, catálogo de produtos, itinerário, carga do dia, caixas/telas, formas de pagamento, visitas com horário e relatórios em PDF. O app funciona sozinho; opcionalmente sincroniza clientes, produtos e a operação com o painel do gestor em Go (`backend/`).


## Novidades da versão 0.23

- **GPS em primeiro plano**: o rastreamento agora usa um **foreground service de localização** com notificação fixa. O motorista pode apagar a tela ou abrir o Waze/Maps que o rastro continua sendo gravado.
- **Notificação com Pausar**: toque em **Pausar** na notificação para encerrar a gravação sem abrir o app; toque na notificação para voltar ao app.
- **Android 14/15**: declara `foregroundServiceType="location"` e as permissões `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION` e `POST_NOTIFICATIONS`; o app pede a permissão de notificação ao iniciar.
- **Fechar a tela de tarefas não para mais o GPS**: o serviço continua com `stopWithTask="false"`. Para parar de verdade, use **Pausar** na notificação, **Pausar GPS** no mapa ou **Sair do aplicativo → Sair e parar**.
- **Envio ao painel**: 5 s com rota aberta, 30 s sem rota, com recuo de 30 s quando o servidor está fora. O snapshot agora leva também o **id do cliente**, o **endereço** e a **forma de pagamento** de cada parada, usados na auditoria e nos relatórios.
- **Painel com o layout Saint Deni**: sidebar, resumo operacional, mapa da rota ativa, motoristas conectados e linha do tempo das paradas, em CSS próprio e sem CDN. A aba **Relatórios** mostra viagens, paradas, pagamentos, caixas/telas e pontos GPS, com histórico de alterações, download em CSV e impressão/PDF. O CSV detalhado e o **Imprimir / PDF** seguem o formato do relatório consolidado de exemplo, com uma seção por rota e cartões numerados por parada, na ordem real de atendimento. O botão **Relatório do dia** abre a data escolhida em outra aba, com a opção **Imprimir dia / PDF**. O gestor pode **editar e salvar** uma viagem, **apagar** a viagem selecionada ou **limpar** todos os relatórios. Clicando no nome do cliente, vê o histórico consolidado e baixa CSV/PDF. Detalhes em [`backend/README.md`](backend/README.md).

## Novidades da versão 0.22

- **Iniciar rota em um campo**: a tela inicial tem **Iniciar rota ▾** com as rotas salvas; um toque começa e o app destaca o cliente mais próximo.
- **Chegada automática**: após ~5 s parado a até 50 m de um cliente da rota, aparece **“Você chegou na …?”** com **Atender**, **Só anotar** e **Agora não**. Exige GPS com precisão de até 40 m, não repete por 10 minutos e não marca entrega sozinho.
- **Início de rota abre o mapa e o GPS**: ao escolher uma rota habitual, o app já abre o mapa e começa a gravar a posição, sem precisar passar por Mais → Mapa e GPS.
- **Forma de pagamento no atendimento**: botão com **Dinheiro, PIX, Boleto e Não informado**; o campo de dinheiro aparece só para Dinheiro.
- **Caixas e telas em duas abas**: no atendimento, **Deixei** mostra as caixas e telas deixadas com botões +/−; **Recolhi** mostra quantas caixas voltaram e o sim/não de telas da noite. As telas recolhidas não são contadas; o gestor corrige o saldo com contagem periódica.
- **Painel do gestor em Go**: servidor com SQLite em WAL, painel e acompanhamento ao vivo por SSE (sem recarregar a página). Veja [`backend/README.md`](backend/README.md).

## Novidades da versão 0.21

- **Iniciar rota em um campo**: a tela inicial mostra **Iniciar rota ▾**. Ao tocar, aparecem as rotas salvas (Confeitaria, Massas • Mauá, Massas • Ribeirão) com a quantidade de clientes; um toque inicia. O sentido padrão é fábrica → mais perto, e há a opção de escolher o sentido antes.
- **Chegada automática**: com a rota aberta, se o motorista ficar cerca de **5 segundos parado a até 50 metros** de um cliente da rota, aparece um aviso **“Você chegou na …?”** com **Atender**, **Só anotar** e **Agora não**. O aviso exige GPS com precisão de até 40 m, não repete por 10 minutos e não aparece para cliente já entregue. O botão **Cheguei** continua funcionando quando o GPS não ajuda.
- **Recolhimento simples**: no atendimento, o motorista informa quantas caixas deixou e quantas recolheu; nas telas informa só quantas deixou e se recolheu as telas da noite. O gestor vê esses números no PDF e corrige o saldo com contagem periódica.

## Novidades da versão 0.2

- **Entregas → Observação e pagamento**: observação por visita, Dinheiro/PIX/Boleto e status pago ou pendente. Forma de pagamento e entrega concluída são independentes. Escolher boleto não significa pago. O registro é manual e pode ser atualizado pelo histórico depois de finalizar o percurso.
- **Compartilhar PDF** em cada entrega ou **Compartilhar PDF do itinerário**: gera relatório local com nome, observações do cliente e da visita, entrega, pagamento e datas. Você escolhe WhatsApp, e-mail ou outro aplicativo na tela de compartilhamento. Nada é enviado automaticamente. O PDF é um relatório, não um comprovante bancário.
- **Navegar**: abre Google Maps, Waze ou mostra o caminho interno. **Navegar próximo** seleciona o primeiro cliente ainda pendente. Volte ao aplicativo para marcar entregue e registrar pagamento.
- **Enviar ao Google Maps**: trechos de até 4 clientes, preservando a ordem. Rotas maiores são divididas em grupos escolhidos por você. No Waze, é enviado um destino por vez.
- Inicie a gravação antes de abrir o navegador para continuar registrando o rastro. A navegação interna mostra o caminho, mas não inclui voz nem trânsito ao vivo. A integração externa usa links públicos, sem chave de API paga do Google Maps.
- Reutilizar itinerário não copia pagamento nem observação da visita anterior. Observações fixas do cliente permanecem.
- Backup v2 inclui todos os novos campos; backups v1 continuam aceitos com pagamentos inicialmente pendentes.

## Novidades da versão 0.4
- **Rota habitual e itinerário separados**: a rota habitual é o modelo (nome, clientes, sequência e pedido). O itinerário é a saída do dia. **Salvar como rota habitual** guarda o modelo a partir de um itinerário finalizado, e **Iniciar rota habitual** cria a saída do dia carregando clientes, sequência e pedidos — sem copiar pagamentos, recolhimentos nem observações da visita anterior. Ajustar a saída não altera o modelo.
- **Pedido habitual e carga do dia**: cada cliente tem quantidades por tipo (caixas, telas de 25 e telas de 30). A tela **Carga do dia** mostra o previsto de cada cliente, permite ajustar o que foi realmente colocado no veículo, tem **Carregado** por cliente e **Marcar tudo como carregado**, e soma separadamente caixas, telas de 25, telas de 30 e o total de pães — 8 telas de 25 = 200 pães, 8 telas de 30 = 240 pães, total 16 telas e 440 pães. Caixas **não** são convertidas em pães.
- **Atendimento em duas abas**: **Deixei** para caixas e telas deixadas, **Recolhi** para caixas recolhidas e telas da noite; contadores com **− / +**; forma de pagamento **Dinheiro, PIX, Boleto ou Não informado**; faltas escolhidas no catálogo; observação da visita e horário de chegada/permanência.
- **Saldos por tipo, sem misturar**: saldo = saldo inicial + deixadas − recolhidas + ajustes. Recolher zero, recolher mais do que entregou hoje ou recolher um tipo que não foi entregue são situações normais e nada bloqueia a finalização. **Saldo inicial** aceita quantidade conhecida, inclusive zero; sem informação o saldo aparece como **a conferir** em vez de zero. **Conferir saldo** guarda a contagem física com data, valor anterior, motivo e um ajuste — o histórico nunca é apagado para corrigir. Divergência é avisada (“faltam 2”, “sobram 3”) e não vira zero silenciosamente. Telas de 25 e de 30 têm saldos independentes.
- **Retornos e resumo**: **Cliente fechado**, **Voltar depois**, **Não realizada** e **Entrega parcial** alimentam a tela **Retornos**; ao voltar, o que já foi entregue ou recolhido é mantido e só as movimentações novas são somadas. **Resumo do itinerário** e **Resumo do dia** mostram atendidos, pendentes, retornos, notas fiscais, carregado, entregue, recolhido e sobras no veículo.
- **Backup v4**: inclui rotas habituais, pedidos, movimentações de embalagens, notas fiscais e situação das paradas. Backups v1, v2 e v3 continuam sendo aceitos na restauração.
## Novidades da versão 0.3 (mantidas neste build)

> **Atualização 0.23:** o serviço em primeiro plano voltou, agora com notificação e tipo `location`, para o GPS continuar com a tela apagada.

- **Rotas com nome**: ao finalizar um percurso, o app oferece **Novo itinerário** e pede o nome da rota (ex.: `Pães decorados`, `Pães frescos • Mauá`). Assim as várias rotas do mesmo dia ficam separadas no histórico. **Reutilizar itinerário** mantém o mesmo nome, em vez de acrescentar “• nova saída”.
- **Ficha do cliente**: toque em um cliente na aba **Clientes** para ver o endereço/observações, as entregas registradas por rota (com data e pagamento) e os botões **Navegar**, **Calcular caminho até aqui**, **Editar** e **Adicionar ao itinerário**.
- **Modo paisagem**: o mapa fica à esquerda e os controles em uma coluna rolável à direita; as demais telas rolam normalmente. O itinerário, a aba e a rota azul calculada são preservados ao girar o aparelho.
- **Restaurar com conferência**: antes de trocar os dados, o app lê e valida o arquivo e mostra o que ele contém (“1 cliente, 3 percursos, 8.412 pontos e 20 entregas”); a substituição só acontece depois de confirmar. O arquivo aceito passou a ter limite de 8 MB (antes 50 MB, que podia esgotar a memória do aparelho). Os PDFs antigos da pasta de cache são apagados após um dia e o PDF agora embute só os caracteres usados: numa página de teste, o arquivo caiu de 786 KB para 13 KB.
- **Anotação de visita por GPS**: ao chegar, com a gravação ativa, o app compara sua posição com os clientes cadastrados e pergunta “Você chegou? Você está na Padaria Central, a aproximadamente 18 metros”. Confirmando, abre o campo **O que deseja anotar?** (ex.: “Entreguei na portaria. Na próxima visita, trazer mais dois pacotes de pães decorados.”) e salva a observação ligada àquela visita, com data e horário. A chegada **não** marca entrega nem pagamento: é só a anotação. O botão **Cheguei** faz o mesmo quando a sugestão não aparece, a lista **Clientes próximos** resolve dois estabelecimentos vizinhos e **Cadastrar cliente aqui** aparece quando ninguém conhecido está perto. As anotações ficam em **Anotações** e também na ficha do cliente.
- **Tela inicial**: o app abre em uma tela com **Abrir o mapa**, **Nova rota**, **Histórico**, **Anotações**, **Exportar/Restaurar backup**, **Configurações** e **Sair do aplicativo**. A tecla voltar do aparelho retorna para essa tela em vez de fechar o app.
- **Bateria**: a gravação deixou de usar serviço em primeiro plano. Com o app aberto, o GPS grava a cada 5 segundos; o mapa só é redesenhado quando chega ponto novo, entrega marcada ou rota recalculada — antes ele se redesenhava a cada 5 segundos mesmo sem mudança, e o app pedia GPS a cada 3 segundos além do serviço. Com a tela apagada ou outro aplicativo na frente, o Android interrompe o serviço: o percurso fica marcado como interrompido e continua de onde parou ao tocar em **Iniciar / retomar**. **Na versão 0.23.3 isso mudou:** o GPS voltou a usar um foreground service com notificação e continua com a tela apagada/Waze.

## Baixar o APK

As versões publicadas ficam em:

**https://github.com/Mlluiz39/rota-em-maos/releases**

Cada tag `v*` dispara o GitHub Actions, que roda testes/lint, gera o APK de debug e o anexa à Release automaticamente. Para publicar uma atualização:

```sh
# ajuste versionCode/versionName em app/build.gradle, faça commit e então:
git tag v0.27.0
git push origin v0.27.0
```

O APK é assinado com a chave de teste `signing/test-debug.keystore`, para permitir atualização por cima da versão anterior. Para produção, configure uma chave de release própria.

## App do motorista (PWA)

O motorista pode usar pelo navegador, sem instalar APK:

**https://painel.saintdenialimentos.com.br/app/**

No iPhone, use Safari → Compartilhar → **Adicionar à Tela de Início**. No Android, use o menu do Chrome → **Instalar aplicativo**.

O endereço antigo `/motorista/` ainda abre a PWA, mas exibe um aviso e aponta para `/app/`. Use sempre `/app/` e adicione esse endereço à tela inicial.

A PWA permite login pelo código do aparelho, cadastrar/editar clientes, escolher os clientes da saída, reutilizar rotas habituais, conferir a carga do dia (previsto e carregado), registrar chegada/visita, caixas/telas, pagamento, faltas, observações, consultar o histórico de saídas e imprimir/salvar em PDF cada saída ou o relatório consolidado do dia de trabalho pelo navegador. Também permite baixar/restaurar um backup local. Os dados ficam salvos no aparelho quando não há internet e são enviados ao painel quando a conexão volta.

O rastreamento é **por visita** (chegada/finalização e última localização), não por GPS contínuo em segundo plano — essa é uma limitação dos navegadores, principalmente no iPhone.

## App Capacitor (Android)

Para aparelhos em que a instalação da PWA não está disponível, o projeto também tem um wrapper Android em [`capacitor/`](capacitor/). Ele carrega a mesma PWA publicada em `/app/`, usa a impressão nativa do Android para os PDFs e instala como um app separado (`br.com.mlluiz.rota.pwa`). O APK é gerado pelo workflow de tag `capacitor-v*` ou localmente conforme [`capacitor/README.md`](capacitor/README.md).

## Painel do gestor (Go)

O painel é opcional e fica em [`backend/`](backend/README.md). Para publicar em uma VPS com HTTPS, veja [`backend/DEPLOY.md`](backend/DEPLOY.md). Ele é compatível com o app 0.27.0 e com os dados do antigo servidor Python.

```sh
cd backend
go build -o painel .
./painel init --name "Motorista 1"
./painel add-device --name "Motorista 2"   # repita para os 6 motoristas
./painel serve
```

O painel abre em `http://127.0.0.1:8765`, com tela de login (usuário `gestor` e a senha de `acesso.json`). Em produção: **https://painel.saintdenialimentos.com.br**. Abra **`/parear`** para ver o código de 6 dígitos de cada aparelho. Para o celular por USB:

```sh
adb reverse tcp:8765 tcp:8765
```

No app: **Mais → Painel do gestor**, endereço `http://localhost:8765` e o **código de 6 dígitos** mostrado em `/parear`. Para uso fora do computador, publique atrás de HTTPS.

O painel usa SSE: a tela do gestor e o mapa ao vivo recebem a atualização assim que o celular envia, sem polling. O banco usa WAL, `busy_timeout` e escrita serializada; é dimensionado para 6 motoristas e um gestor.

## Instalar sem perder os dados anteriores

Esta versão instala separadamente como **SaintDeni Rotas 0.19**. A chave de teste da primeira versão não estava mais disponível; uma instalação independente evita exigir a remoção do aplicativo antigo.

1. No app antigo, pause o GPS e abra **Histórico → Exportar backup**.
2. Instale o novo APK.
3. No **SaintDeni Rotas 0.19**, use **Histórico → Restaurar** e escolha o JSON exportado.
4. Confira seus clientes e rastros. Não remova o antigo antes de conferir. Grave novos percursos em apenas um deles.

Para próximas compilações pessoais, a chave de teste desta versão está incluída em `signing/test-debug.keystore` (senha padrão `android`), ignorada pelo Git. Guarde este ZIP. Para produção, crie e proteja uma chave de release própria. O backup v4 não deve ser importado nas versões v1 e v2 (elas não conhecem anotações de visita nem movimentações de embalagens).

Referências de integração: https://developers.google.com/maps/documentation/urls/get-started e https://developers.google.com/waze/deeplinks/

## Rotina do dia em cinco passos
1. **Iniciar rota habitual** (confeitaria da manhã, pães frescos • Mauá, pães frescos • Ribeirão Pires) ou **+ Nova rota** para uma saída em branco.
2. **Carga do dia**: confira o previsto por cliente, ajuste o que está no veículo e marque **Carregado**.
3. **Atender parada** ao chegar: usar **Entreguei tudo** quando for o pedido completo, ajustar quando for parcial, informar o que foi recolhido e confirmar.
4. Se o cliente estiver fechado, use **Situação** e siga para o próximo; ele aparece em **Retornos**.
5. **Finalizar** o itinerário: o resumo mostra o que foi entregue, recolhido e sobrou, e você pode salvar o modelo como rota habitual.
## Instalar e experimentar

Se recebeu o APK, transfira-o para o Android e abra para instalar. É uma compilação de teste (debug). Autorize a instalação desse arquivo quando o Android solicitar. Android mínimo: 8.0.

1. Abra o aplicativo com o GPS ligado. Na tela inicial toque em **Abrir o mapa** e depois em **Iniciar / retomar**.
2. Autorize a localização **precisa** e as **notificações**. Toque novamente em iniciar.
3. Aguarde o sinal em local aberto. O GPS fica em primeiro plano com uma notificação fixa: pode apagar a tela ou abrir o Waze/Maps que o rastro continua. Para parar, use **Pausar** na notificação ou **Pausar GPS** no mapa.
4. Ao chegar ao cliente, o app pergunta “Você chegou?”. Confirme, escreva a anotação e salve. Se a sugestão não aparecer, use **Cheguei**.
5. Para um cliente novo, toque em **Cadastrar cliente aqui**, informe o nome e as observações. O cliente também entra no itinerário atual.
5. Em **Clientes**, adicione clientes conhecidos ao itinerário. Em **Entregas**, ajuste a ordem com as setas e toque em **Calcular pendentes**.
6. O cálculo pede autorização para enviar as coordenadas ao OSRM. A rota sugerida fica azul, e a registrada pelo GPS fica verde.
7. Marque cada parada como **Entregue**. Ao terminar, toque em **Finalizar percurso**.
8. Ao finalizar, o app oferece criar e nomear o próximo itinerário. Em **Histórico**, consulte, reutilize ou exporte seu backup JSON.

O cadastro inicial precisa de uma posição recente e com precisão de até 60 metros. Não existe busca automática por endereço nesta versão. “Calcular até aqui” usa a localização atual e um cliente cadastrado.

## Tela apagada e interrupções

O serviço de localização é iniciado com o app visível e para quando o app sai da frente (tela apagada ou outro aplicativo aberto), porque a gravação é pensada para acompanhar o entregador com o app aberto. Não exige permissão de localização “o tempo todo”. Usa o GPS do Android a cada aproximadamente 5 segundos, elimina ruído e salva cada ponto aceito no SQLite. Funciona sem internet para gravar os pontos, desde que o aparelho tenha sinal de GPS.

Alguns fabricantes encerram aplicativos em economia de energia. No seu TECNO, confira em Informações do app > Bateria a opção que permite funcionamento em segundo plano (o nome varia). Faça o teste de campo abaixo antes de usar numa jornada inteira. O app não promete continuidade se o sistema matar o processo, se o aparelho reiniciar ou se você forçar a parada.

Uma interrupção preserva os pontos gravados. Ao reabrir, toque em **Iniciar / retomar**. Uma nova seção de rastro é criada, sem desenhar uma linha inventada sobre o intervalo perdido. A pausa é feita pelo botão do mapa ou pela tela inicial. Não há reinício automático após reboot.

## Mapas e cálculo

- Mapa: osmdroid 6.1.20 + tiles OpenStreetMap com atribuição e User-Agent próprio. Não há download em massa de mapas offline.
- Caminho: API pública de demonstração OSRM, perfil carro, até 24 destinos por cálculo. Requer internet, pode falhar ou ser limitada. Não é uma infraestrutura garantida de produção.
- A sequência é definida pelo usuário; não há otimização automática da ordem, trânsito ao vivo, recálculo automático, instruções de conversão ou voz.
- Distâncias e tempos são estimativas. O rastro real permanece separado da rota sugerida.
- Rotas azuis são temporárias e podem ser recalculadas. Clientes, sequência, entregas, horários e rastros ficam salvos.
- As paradas aparecem numeradas na lista e nos títulos dos marcadores ao tocá-los; os ícones no mapa são pinos convencionais.
- Biblioteca osmdroid está arquivada. Foi escolhida para este protótipo simples; antes de ampliar/distribuir, avaliar migração para um renderizador mantido e contratar/hospedar um serviço de mapas/rotas.

## Privacidade e backup

Não há analytics, login nem upload automático do rastro. Tiles solicitados revelam a área visualizada ao provedor do mapa. Ao calcular, posição de origem e coordenadas dos destinos são enviadas ao OSRM; nomes e observações não. Os termos dos provedores se aplicam.

Exportar backup (na tela inicial, no Histórico ou em Configurações) salva clientes, percursos, pontos, visitas e entregas em JSON. Guarde uma cópia segura: ela contém localizações pessoais e não é criptografada. Restaurar substitui os dados locais após confirmação, com validação e transação; arquivo inválido causa rollback. Não restaure enquanto grava. Backups de até 8 MB são aceitos, e a restauração mostra a contagem do arquivo antes de substituir. Desinstalar o app apaga os dados locais.

## Abrir e compilar no computador

1. Extraia este ZIP e abra a pasta **rota-entregas** no Android Studio.
2. Use JDK 17 ou 21 e instale Android SDK Platform 35. Deixe o Gradle sincronizar.
3. Conecte seu celular com depuração USB e use Run, ou gere um APK de debug.

Windows PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

Linux/macOS:

```sh
chmod +x gradlew
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Saída: `app/build/outputs/apk/debug/app-debug.apk`. Não há dependência de Node ou PowerShell scripts npm. Não envie `local.properties`, dados reais, backups ou chaves de assinatura ao GitHub. Para distribuir/atualizar versões, configure uma chave de release sua; use a chave de teste incluída somente para uso pessoal; crie uma chave privada própria para produção.

## Organização

- `MainActivity.java`: quatro telas nativas, mapa, permissões, planejamento, backup.
- `TrackingService.java`: foreground service de localização com notificação, gravação incremental e ação Pausar.
- `Store.java`: SQLite, itinerários, entregas e restauração transacional.
- `Router.java`: cliente HTTPS OSRM com timeout e limites de leitura.
- `TrackRules.java`: regras puras de aceitação de pontos.
- `app/src/test`: testes de pontos imprecisos, antigos, saltos e ruído.

## Teste de campo obrigatório antes do uso diário

1. Grave 10–15 minutos, incluindo ao menos 5 minutos com a tela apagada. Confirme pontos e curvas reais no rastro após desbloquear.
2. Repita sem internet (mantenha GPS ligado); confira rastro salvo e falha compreensível no cálculo online.
3. Cadastre dois clientes, troque a ordem, marque uma entrega, finalize e reutilize o itinerário. A nova saída deve começar com entregas pendentes e sem copiar o rastro antigo.
4. Pause e retome. Não deve haver linha ligando o intervalo parado.
5. Exporte backup; restaure e confira clientes, trajetos e horários. Teste arquivo inválido: dados anteriores devem permanecer.
6. Teste GPS desligado, permissão negada e reinício do telefone. Abra e retome manualmente quando necessário.

## Referências técnicas

- https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- https://developer.android.com/develop/background-work/services/fgs/service-types#location
- https://project-osrm.org/docs/v5.24.0/api/
- https://operations.osmfoundation.org/policies/tiles/
- https://github.com/osmdroid/osmdroid

A exportação usa PDFBox Android e fontes DejaVu incorporadas, com licenças incluídas. Caracteres sem glifo são representados pelo código Unicode. O PDF é criado offline no celular; o envio pelo aplicativo escolhido pode exigir internet.

Consulte VALIDACAO.md para o resultado real dos testes realizados nesta entrega.

## Privacidade de dados

Este repositório é **público**. Notas fiscais, relatórios de clientes e backups JSON contêm dados pessoais (nome, endereço, valores) e **não devem ser versionados**. O `.gitignore` já bloqueia `pdf/`, `rota-em-maos-backup*.json`, `Roteiro_*.pdf` e `*.apk`. Os arquivos que ainda existirem no histórico precisam ser removidos com reescrita de histórico; até lá, mantenha o repositório privado.
