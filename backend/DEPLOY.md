# Colocar o painel no ar em uma VPS

O painel é um binário Go com SQLite. Para seis motoristas, uma VPS pequena é suficiente:

- **1 vCPU**
- **1 GB de RAM**
- **20 GB de SSD**
- Ubuntu 24.04 LTS (ou 22.04)
- Um domínio ou subdomínio, por exemplo `painel.suaempresa.com.br`

O servidor Go escuta apenas em `127.0.0.1:8765`; o **Caddy** na frente cuida do HTTPS e do SSE. Não abra a porta `8765` na internet.

## 1. DNS

No painel do seu provedor de domínio, crie um registro:

```text
Tipo: A
Nome: painel
Valor: IP_DA_VPS
```

Se a VPS tiver IPv6, crie também um `AAAA`. Espere a propagação.

## 2. Compilar e enviar

Na sua máquina, dentro de `backend/`:

```sh
CGO_ENABLED=0 GOOS=linux GOARCH=amd64 \
  go build -trimpath -ldflags="-s -w" -o painel .

scp painel deploy/saintdeni.service deploy/Caddyfile deploy/backup.sh \
  root@IP_DA_VPS:/tmp/
```

Se a VPS for ARM (por exemplo Ampere), use `GOARCH=arm64`.

O binário fica em torno de 13 MB e é estático, sem depender de bibliotecas do sistema.

## 3. Usuário e pastas na VPS

```sh
adduser --system --group --home /opt/saintdeni --shell /usr/sbin/nologin saintdeni
install -d -o saintdeni -g saintdeni /opt/saintdeni
install -d -m 0700 -o saintdeni -g saintdeni /var/lib/saintdeni
install -m 0755 /tmp/painel /opt/saintdeni/painel
```

## 4. Criar os acessos

Começando do zero:

```sh
sudo -u saintdeni /opt/saintdeni/painel init --data /var/lib/saintdeni --name "Motorista 1"
sudo -u saintdeni /opt/saintdeni/painel add-device --data /var/lib/saintdeni --name "Motorista 2"
# repita para os outros quatro
```

A senha do gestor e as chaves ficam em `/var/lib/saintdeni/acesso.json` (modo `0600`). Os **códigos de 6 dígitos** aparecem depois em `/parear`, onde também é possível **cadastrar e remover motoristas**. Remover o acesso não apaga o histórico; para apagar de vez, use **Remover histórico** na seção de aparelhos antigos.

### Reaproveitar o banco atual

Pare o servidor local antes. Faça um backup consistente:

```sh
sqlite3 app/backend/data/rotas.db ".backup '/tmp/rotas.db'"
scp /tmp/rotas.db app/backend/data/acesso.json root@IP_DA_VPS:/tmp/
```

Na VPS:

```sh
install -m 0600 -o saintdeni -g saintdeni /tmp/rotas.db /var/lib/saintdeni/rotas.db
install -m 0600 -o saintdeni -g saintdeni /tmp/acesso.json /var/lib/saintdeni/acesso.json
```

O Go cria as tabelas de auditoria que faltarem na primeira execução.

## 5. Serviço systemd

```sh
install -m 0644 /tmp/saintdeni.service /etc/systemd/system/saintdeni.service
systemctl daemon-reload
systemctl enable --now saintdeni
systemctl status saintdeni --no-pager
journalctl -u saintdeni -f
```

Teste local:

```sh
curl -I http://127.0.0.1:8765/
# deve responder 401 sem login
```

## 6. HTTPS com Caddy

Instale o Caddy:

```sh
apt update
apt install -y caddy
```

Edite `/tmp/Caddyfile` e troque `painel.exemplo.com` pelo seu domínio:

```caddyfile
painel.suaempresa.com.br {
	reverse_proxy 127.0.0.1:8765 {
		flush_interval -1
	}
	header {
		Strict-Transport-Security "max-age=31536000; includeSubDomains"
		X-Content-Type-Options "nosniff"
		Referrer-Policy "no-referrer"
	}
}
```

Ative:

```sh
install -m 0644 /tmp/Caddyfile /etc/caddy/Caddyfile
systemctl reload caddy
systemctl status caddy --no-pager
```

O Caddy emite e renova o certificado Let's Encrypt automaticamente. As portas **80** e **443** precisam estar liberadas.

## 7. Firewall

```sh
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw enable
ufw status
```

Não libere `8765`. Se o provedor tiver firewall externo, libere apenas 22, 80 e 443.

## 8. Testar

```sh
curl -I https://painel.suaempresa.com.br/
```

Abra no navegador, entre com:

- usuário **gestor**
- senha do campo `gestor` em `/var/lib/saintdeni/acesso.json`

Depois abra:

```text
https://painel.suaempresa.com.br/parear
```

Copie o código de 6 dígitos de cada motorista.

## 9. Conectar os celulares

No app: **Mais → Painel do gestor**

- Endereço: `https://painel.suaempresa.com.br`
- Código: o código de 6 dígitos do aparelho em `/parear`

Repita para os seis celulares. O código é uma senha curta; se vazar, use **Gerar novo código** em `/parear`. O token longo antigo continua aceito, mas o código é o caminho simples.

## 10. Backup

Instale o `sqlite3` e o script:

```sh
apt install -y sqlite3
install -m 0755 /tmp/backup.sh /usr/local/sbin/saintdeni-backup
```

Agende no cron do root:

```cron
0 2 * * * /usr/local/sbin/saintdeni-backup
```

O script usa `sqlite3 .backup` (seguro com o servidor rodando), copia `acesso.json` e mantém 30 dias em `/var/backups/saintdeni`. Copie essa pasta para outro lugar/offsite.

## 11. Atualizar

```sh
# na sua máquina
CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -trimpath -ldflags="-s -w" -o painel .
scp painel root@IP_DA_VPS:/tmp/painel.new

# na VPS
/usr/local/sbin/saintdeni-backup
systemctl stop saintdeni
install -m 0755 /tmp/painel.new /opt/saintdeni/painel
systemctl start saintdeni
journalctl -u saintdeni -n 50 --no-pager
```

O schema é criado/atualizado automaticamente; faça backup antes.

## 12. Segurança e operação

- Use **HTTPS sempre**. O código de 6 dígitos é uma senha curta e o limite é de 12 tentativas erradas por minuto por IP.
- Mantenha `/parear` apenas para o gestor; ele exige login.
- Se quiser fechar ainda mais, restrinja `/parear` por IP/VPN no Caddy ou use o firewall do provedor.
- Troque a senha do gestor se ela tiver sido compartilhada; edite `acesso.json` com o serviço parado e suba de novo.
- O SQLite em WAL aguenta os seis motoristas. O consumo do processo fica em torno de 15–30 MB de RAM.
- O histórico de GPS cresce cerca de 30–35 mil pontos/dia com seis motoristas. O disco de 20 GB cobre meses, mas planeje retenção/expurgo.
- Monitore `journalctl -u saintdeni` e `df -h`.
- Se o provedor usar proxy/CDN na frente, confirme que o SSE não está sendo bufferizado; o Caddy já vai com `flush_interval -1`.

## Alternativa sem domínio

Para testar antes do DNS, use o IP da VPS e um domínio temporário ou `sslip.io` (por exemplo `painel.IP.sslip.io`). O app exige HTTPS; não use HTTP público para enviar códigos.

## Distribuição sem Play Store

Em **Parear aparelho**, o gestor pode baixar os APKs ou copiar os links públicos
`/baixar/nativo`, `/baixar/capacitor` e `/app/`. Os links não contêm códigos de
pareamento. Envie o código separadamente e apenas ao motorista autorizado.

- Para o nativo, incremente `versionCode` e `versionName` em `app/build.gradle`.
  Publique o commit e a tag `vX.Y.Z`.
- Para o instalador Capacitor, incremente os dois campos em
  `capacitor/android/app/build.gradle`. Publique o commit e a tag `capacitor-vX.Y.Z`.
- Para a PWA, incremente `pwaVersion` em `backend/pwa.go`, compile e publique o
  painel na VPS. A PWA e o Capacitor carregam a interface do servidor. O Android
  nativo é independente.

Os workflows de tags geram os APKs e criam releases públicas no GitHub.
Use versões numéricas crescentes e iguais na tag e no Gradle. Cada versão deve
ter uma tag nova. O painel consulta as 100 publicações mais recentes ao iniciar
e a cada cinco minutos. Ignora rascunhos e pré-lançamentos. Procura os nomes
`SaintDeni-Rotas-X.Y.Z-debug.apk` e `SaintDeni-Rotas-Capacitor-X.Y.Z-debug.apk`,
também aceitando o sufixo `-release.apk`.

O servidor precisa de acesso HTTPS à API e aos arquivos do GitHub. Ele confere
tamanho, SHA-256 e presença do manifesto antes de publicar em `<data>/apks`.
Se a atualização falhar, a versão anterior continua disponível. Consulte os
registros com `journalctl -u saintdeni`. Recarregue a tela de pareamento para
ver a nova versão. A instalação dos APKs no celular é manual.

**Assinatura** — Os workflows atuais geram APKs de teste com uma chave pública
no repositório. Para produção, use uma chave privada fora do repositório,
com cópia segura e segredos da CI. Planeje a migração dos aparelhos e faça
backup antes de trocar a assinatura, pois o Android pode exigir reinstalação.
