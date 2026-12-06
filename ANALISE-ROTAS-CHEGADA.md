# Análise: seletor de rotas e chegada automática no cliente

**Data:** 04/12/2026  
**Tipo:** análise de UX e implementação no app Android atual  
**Contexto:** o app já tem três rotas salvas — Confeitaria, Massas • Mauá e Massas • Ribeirão — e o cadastro de clientes por GPS.

---

## 1. Resumo executivo

Duas mudanças resolvem o que você pediu:

1. **Um campo “Iniciar rota”** na tela inicial. Ao tocar, aparece uma lista com as três rotas salvas: **Confeitaria**, **Massas • Mauá** e **Massas • Ribeirão**. Um toque inicia a rota; o sentido (fábrica → mais perto) é o padrão e pode ser mudado depois.
2. **Chegada automática** só quando o motorista está **parado há ~5 segundos** perto de um cliente da rota. O app mostra um aviso discreto: **“Você chegou na Padaria Central?”**, com **Atender**, **Só anotar** e **Agora não**.

O sistema de localização do cliente, o mapa, o cadastro por GPS e o rastreamento continuam como estão. A chegada automática é um **atalho**, não uma etapa obrigatória: se o GPS falhar, o botão **Cheguei** continua funcionando.

---

## 2. O que existe hoje (e o que muda)

| Hoje | Comportamento | O que muda |
|---|---|---|
| **Tela inicial** | Lista um botão “Iniciar roteiro [nome]” para cada rota salva | Vira **um campo “Iniciar rota”** que abre a lista das três |
| **Início da rota** | `askDirection()` pergunta “fábrica → mais perto / mais longe / começar por um cliente” | Inicia direto no padrão; “Mudar o sentido” fica como opção |
| **Chegada** | `suggestVisit()` pergunta “Você chegou?” assim que o GPS chega a **100 m**, sem esperar | Só depois de **~5 s parado**, com raio menor e filtros |
| **Onde aparece** | Só na aba do mapa (`tab==0`) | Pode aparecer na tela inicial, na rota e no mapa; se houver diálogo aberto, o banner fica atrás dele |
| **Repetição** | Um `Set` por viagem/cliente; sem cooldown | Cooldown de 10 min ou até sair do raio; “Agora não” silencia |
| **Atualização do GPS** | A Activity pede a cada **30 s** quando está gravando; o serviço pede a cada 5 s | A Activity também precisa de **5 s** (ou usar o ponto do serviço) |
| **Chegada manual** | Botão **Cheguei** no mapa | Continua existindo, como fallback |

### O que está bom e deve ser preservado

- Cadastro de clientes por GPS e sugestão de **clientes próximos**.
- Mapa, rastro, `TrackRules` (precisão, idade e salto) e o serviço de gravação.
- Botão **Cheguei** para quando o GPS não ajudar.
- Aviso da fábrica (`factoryPromptIfNear`) com prioridade sobre o cliente.

---

## 3. Seletor de rotas

### Tela inicial sem rota aberta

```
┌──────────────────────────────┐
│ Rota de hoje                 │
│                              │
│  ┌────────────────────────┐  │
│  │   INICIAR ROTA      ▾  │  │
│  └────────────────────────┘  │
│  3 rotas salvas              │
│                              │
│  Mapa                        │
│  Mais                        │
└──────────────────────────────┘
```

- O campo não é digitação: é um cartão/botão que abre a lista.
- O texto “3 rotas salvas” vem de `db.routes().size()`; se não houver, mostra “Nenhuma rota salva” e um atalho para criar.

### Ao tocar em “Iniciar rota”

```
┌──────────────────────────────┐
│ Iniciar rota                 │
│                              │
│  Confeitaria • 12 clientes   │
│  Massas • Mauá • 18 clientes │
│  Massas • Ribeirão • 15      │
│                              │
│  Sentido: Fábrica → mais perto ▾
└──────────────────────────────┘
```

- Cada linha é um botão; um toque **inicia** a rota.
- O padrão é **Fábrica → mais perto**; “Sentido” permite “mais longe” ou “começar por um cliente” sem atrapalhar o caso comum.
- Se a rota não tiver clientes, a linha fica desabilitada com “sem clientes”.
- As rotas vêm de `db.routes()`, na ordem salva (nome); nada de nomes fixos no código.

### Se já existe rota aberta

```
┌──────────────────────────────┐
│ Rota em andamento            │
│ Massas • Mauá • 7 de 18      │
│                              │
│  ┌────────────────────────┐  │
│  │      CONTINUAR         │  │
│  └────────────────────────┘  │
│  Finalizar rota              │
└──────────────────────────────┘
```

- O campo “Iniciar rota” não aparece enquanto houver rota aberta.
- Se o motorista tentar iniciar outra, o app oferece **Finalizar a atual e iniciar** ou cancelar; nunca dois roteiros abertos.
- Isso já é a regra do banco (`openTrip()`); a UI só precisa deixar claro.

### Por que um campo, e não três botões

- A tela inicial fica limpa: uma ação principal.
- As três rotas cabem numa lista, com nome e quantidade de clientes.
- O motorista não precisa procurar o botão certo no meio de outros.
- Se um dia houver mais rotas, a lista continua funcionando; três botões fixos não.

---

## 4. Chegada automática no cliente

### O aviso

```
┌──────────────────────────────┐
│ Você chegou na Padaria Central? │
│                              │
│  [ ATENDER ]   [ SÓ ANOTAR ] │
│  [ AGORA NÃO ]               │
└──────────────────────────────┘
```

- **Atender**: abre a tela de atendimento da parada (entrega, falta, pagamento).
- **Só anotar**: abre a anotação de visita, como o “Cheguei” faz hoje.
- **Agora não**: fecha e não insiste por 10 minutos ou até o motorista sair do raio.
- O aviso é um **banner** na parte de baixo, não um diálogo que bloqueia o mapa. Se o motorista ignorar, ele some sozinho depois de ~20 s.
- Uma vibração curta ajuda, sem som.

### Quando aparece

O aviso só aparece quando **todas** as condições valem:

| Condição | Valor sugerido | Por quê |
|---|---|---|
| Rota aberta | sim | Sem rota, não há “cliente da vez” |
| Distância até um cliente da rota | **≤ 50 m** | 100 m é longe demais e dispara na rua errada |
| Precisão do GPS | **≤ 40 m** | Evita aviso com posição ruim |
| Velocidade | **≤ 1,5 m/s** (≈ 5,4 km/h) | Parado ou quase parado; não avisa passando de carro |
| Tempo parado | **≥ 5 s** | Evita falsos positivos de semáforo/esquina |
| Deslocamento desde o início da parada | **≤ 12 m** | Confirma que ficou no lugar |
| Cliente ainda não atendido | sim | Não avisa de novo em cliente já entregue |
| Sem aviso recente para o mesmo cliente | 10 min | Evita insistência |
| Fora do raio da fábrica | sim | Na fábrica, o aviso da fábrica tem prioridade |

Com GPS a cada 5 s, o aviso tende a aparecer **entre 5 e 10 segundos** depois de parar. Não é instantâneo, e tudo bem: a promessa é “uns 5 segundos”, não “no mesmo segundo”.

### Como calcular (regra pura, testável)

```
se não há rota aberta: ignora
se precisão > 40 m: ignora
se velocidade > 1,5 m/s: zera candidato
cliente = parada mais próxima da rota, ≤ 50 m, não entregue
se cliente == null: zera candidato
se mudou de cliente: candidato = cliente; desde = agora; âncora = posição
se distância da âncora > 12 m: zera desde e âncora
se agora − desde ≥ 5 s e não silenciado: mostra aviso
```

- `Location.getSpeed()` quando disponível; se não, deslocamento entre fixes.
- `SystemClock.elapsedRealtime()` para não depender do relógio da parede.
- `TrackRules` já filtra precisão e idade; a nova regra `ArrivalRules` cuida de distância, velocidade e tempo parado.
- O mesmo cálculo serve para teste unitário, sem Android.

### Vários clientes próximos

- Se dois clientes estão a menos de 50 m, o aviso aponta o **mais próximo**; para escolher outro, toque em **Agora não** e use **Cheguei** (que lista os clientes próximos).
- O app não adivinha quando a distância é praticamente a mesma; nesse caso, o **Cheguei** manual resolve.
- Se o cliente mais próximo é o que ele já atendeu, o próximo pendente é considerado.

### Cliente que voltou (fechado, voltar depois, parcial)

- Inclua paradas com status **pendente, voltar depois, fechado e parcial** (parcial continua pendente de retorno).
- O texto pode ser **“Você voltou na Padaria Central?”** quando já houve visita; senão, “Você chegou na…”.
- Cliente **entregue** não gera aviso.

### O que não deve acontecer

- Avisar a 100 m, na rua de trás.
- Avisar passando em frente a 30 km/h.
- Avisar duas vezes no mesmo minuto.
- Avisar cliente de outra rota só porque está perto.
- Avisar com GPS ruim e mandar o motorista para o cliente errado.
- Cobrir a tela de atendimento ou um diálogo aberto.
- Impedir o uso do botão **Cheguei** quando o aviso não aparecer.

---

## 5. Casos de borda

| Situação | Comportamento |
|---|---|
| **Semáforo em frente ao cliente** | Para 5 s, pode avisar; “Agora não” silencia por 10 min |
| **Cliente em galpão/estacionamento grande** | Raio de 50 m pode ser pouco; permitir 50–100 m por cliente, se necessário |
| **GPS impreciso (rua estreita, telhado)** | Precisão > 40 m: não avisa; **Cheguei** manual continua |
| **Dois clientes no mesmo endereço** | Lista para escolher; não escolhe sozinho |
| **Cliente já entregue** | Não avisa |
| **Cliente de outra rota** | Não avisa; “Cheguei” manual ainda sugere clientes próximos |
| **Motorista abre o Waze** | O foreground service continua gravando a posição; o banner não aparece enquanto o app está atrás. Ao voltar, se ainda estiver parado, avisa. |
| **Rota aberta e fábrica perto** | Aviso da fábrica tem prioridade; cliente não avisa |
| **Motorista está na tela de atendimento** | Não avisa de novo para o mesmo cliente |
| **Aviso ignorado** | Some em ~20 s; pode voltar depois de sair e retornar |
| **App fechado/reiniciado** | O silêncio em memória se perde; pode avisar de novo; aceitável |
| **Celular sem velocidade** | Usa deslocamento entre fixes; se não der, exige 10 s parado |

---

## 6. Implementação no app atual

### Seletor de rotas

| Onde | Mudança |
|---|---|
| `homeScreen()` | Trocar a lista de botões “Iniciar roteiro …” por um cartão **Iniciar rota** que chama `routePicker()` |
| `routePicker()` | Mostrar as rotas com nome e quantidade; ao tocar, chamar `startRoute(route,false,null)` direto |
| `askDirection()` | Deixar de ser obrigatório; virar opção **Sentido** no seletor ou na tela da rota |
| `startRoute()` | Já existe e já valida `openTrip()`; manter |
| Rota aberta | `homeScreen()` mostra **Continuar** e **Finalizar**; não mostra “Iniciar rota” |

### Chegada

| Onde | Mudança |
|---|---|
| `listen()` | Pedir GPS a cada **5 s** com o app visível e rota aberta (hoje pede 30 s quando grava) |
| `onLocationChanged()` | Chamar `maybePromptArrival(l)` no lugar de `suggestVisit(l)` |
| `suggestVisit()` | Substituir pela regra de chegada (distância, velocidade, 5 s, cooldown) |
| `prompted` | Trocar o `Set` por um mapa `cliente → próximo horário permitido` (cooldown) |
| `factoryPromptIfNear()` | Manter a prioridade; a chegada de cliente não roda se a fábrica estiver perto |
| Aviso | Banner na parte de baixo, com `promptVisible` para não empilhar |
| `arrived()` | Manter o botão **Cheguei** como fallback |
| Teste | Criar `ArrivalRules` puro (distância, precisão, velocidade, tempo) e testes em `app/src/test` |

### Sobre a atualização de 5 s

Hoje o `TrackingService` grava a cada 5 s, mas a `MainActivity` pede posição a cada 30 s quando a gravação está ativa. Para o aviso de 5 s, há três caminhos:

1. **Mais simples:** mudar a Activity para 5 s enquanto estiver visível e com rota aberta. O serviço já pede 5 s; o consumo extra é pequeno porque é o mesmo GPS.
2. **Mais econômico:** o serviço avisa a Activity a cada ponto aceito (callback/broadcast local); a Activity não pede posição duplicada.
3. **Sem mexer no GPS:** a Activity lê o último ponto gravado no SQLite a cada 5 s e calcula a chegada por deslocamento (sem velocidade). Funciona, mas perde a velocidade e depende do ponto ter sido aceito.

Recomendação: começar pelo caminho 1 e, se a bateria reclamar, evoluir para o 2.

### Aviso de chegada: banner, não diálogo

- Um `AlertDialog` bloqueia o mapa e interrompe o que o motorista está fazendo.
- Um banner no rodapé com três botões resolve e pode sumir sozinho.
- Se o app estiver em outra tela (rota, parada), o banner pode aparecer no rodapé; se houver um diálogo aberto, espera.
- Vibração curta opcional (`VIBRATE` já está no manifesto).

---

## 7. Testes e critérios de aceite

### Critérios

- [ ] Tocar em **Iniciar rota** mostra as três rotas salvas com nome e quantidade de clientes.
- [ ] Um toque inicia a rota no sentido padrão (fábrica → mais perto).
- [ ] “Sentido” permite mudar para mais longe ou começar por um cliente, sem bloquear o caso comum.
- [ ] Com rota aberta, não é possível iniciar outra sem finalizar a atual.
- [ ] Passar a 30 km/h a 30 m do cliente **não** mostra aviso.
- [ ] Parar a 40 m do cliente por 6 s **mostra** “Você chegou na …?” com o nome correto.
- [ ] “Agora não” não repete por 10 min ou até sair do raio.
- [ ] Cliente já entregue não gera aviso.
- [ ] Dois clientes próximos mostram lista.
- [ ] Precisão > 40 m não gera aviso.
- [ ] **Cheguei** manual continua funcionando.
- [ ] Aviso da fábrica continua tendo prioridade.

### Teste de campo

1. Simular deslocamento com app de localização falsa: passar a 30 km/h, depois parar 6 s a 30 m.
2. Repetir com dois clientes a 20 m um do outro.
3. Repetir com precisão ruim (modo avião/GPS fraco) e conferir que não avisa.
4. Marcar um cliente como entregue e passar de novo: não avisa.
5. Tocar “Agora não”, sair 200 m e voltar: só avisa depois do cooldown.
6. Medir bateria em 30 min com a tela ligada e GPS a 5 s.

---

## 8. Limitações e trade-offs

| Limitação | Efeito | Mitigação |
|---|---|---|
| **App em segundo plano** | Com o Waze na frente, o foreground service continua a posição; o banner não aparece na hora | Ao voltar, se ainda estiver parado, avisa; notificação permite pausar |
| **GPS impreciso** | Pode não avisar ou avisar o cliente errado | Precisão ≤ 40 m; lista quando há dúvida; **Cheguei** manual |
| **5 s parado** | Aviso não é instantâneo | É o comportamento pedido; 5–10 s é aceitável |
| **Raio de 50 m** | Pode ser pouco para pátios grandes | Ajuste por cliente ou 50–100 m |
| **Saldo de embalagens** | Sem contagem, fica estimado | Contagem periódica do gestor (já definido) |
| **Bateria** | GPS a 5 s consome mais | Serviço já usa 5 s; evitar pedido duplicado |
| **Rotas com nomes diferentes** | Nada fixo no código | Lista vem de `db.routes()` |

---

## 9. Próximos passos

1. **Ajustar a tela inicial** para o cartão **Iniciar rota** e a lista das três rotas.
2. **Trocar `suggestVisit()`** pela regra `ArrivalRules` com 50 m, 5 s, velocidade e cooldown.
3. **Ajustar `listen()`** para 5 s com o app visível e rota aberta.
4. **Criar o banner** de chegada com **Atender / Só anotar / Agora não**.
5. **Testar em campo** com o TECNO, incluindo Waze na frente e GPS fraco.
6. **Validar em campo** o foreground service da 0.23 com tela apagada, Waze na frente e economia de bateria do TECNO.

Se quiser, o próximo artefato pode ser o **protótipo das duas telas** (seletor de rotas e banner de chegada) ou a **regra `ArrivalRules` com testes** para entrar direto no código.
