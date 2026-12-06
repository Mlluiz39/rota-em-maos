> **Legado:** o backend principal agora é o Go em [`../../backend/`](../../backend/README.md). Este servidor Python continua compatível com os mesmos dados e pode ser usado para comparar o comportamento antigo.

# Painel do gestor

O servidor usa Python 3.10 ou superior e SQLite. Execute na pasta do projeto Android.

    python3 backend/server.py init
    python3 backend/server.py serve

O primeiro comando cria as credenciais em `backend/data/acesso.json`. Use `init` apenas na primeira instalação. O segundo inicia o painel em http://localhost:8765. Entre com o usuário **gestor** e a senha do campo **gestor**. Os horários do painel usam o fuso do computador servidor.

## Conectar o Android

Para testar com um celular conectado por USB e com depuração USB autorizada, execute no computador:

    adb reverse tcp:8765 tcp:8765

No app, abra **Mais → Painel do gestor**. Digite `http://localhost:8765` e a chave do motorista que está em **aparelhos** no arquivo de acesso. Toque em **Conectar**. Reabra essa tela para consultar o último resultado.

Para cada celular adicional, cadastre uma chave própria:

    python3 backend/server.py add-device --name "Motorista 2"

## Usar durante a rota

Para acesso fora do computador, configure um domínio com HTTPS e um proxy reverso apontando para `127.0.0.1:8765`. Use esse endereço HTTPS no celular e no navegador do gestor. Mantenha o processo do servidor em execução e faça backup da pasta privada `backend/data`.

Enquanto o app está aberto e conectado, ele tenta enviar os registros a cada **5 segundos com rota aberta** (30 segundos sem rota). A tela do gestor atualiza a cada 20 segundos e mostra a hora de recebimento e a da medição de GPS. Os registros ficam no aparelho durante a falta de rede. O envio é retomado ao abrir o app com conexão. Cada celular envia as rotas abertas e as finalizadas desde o pareamento. Nova tentativa atualiza a mesma rota. O painel mantém a última situação recebida e permite abrir a posição registrada no mapa.
