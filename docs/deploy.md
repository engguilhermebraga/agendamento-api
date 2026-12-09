# Deploy num servidor próprio (VPS)

Passo a passo para publicar a aplicação num servidor Linux com Docker: o mesmo `docker-compose.yml`
do projeto (app + MySQL 8.4), com o [Caddy](https://caddyserver.com/) na frente cuidando do HTTPS.
O exemplo usa uma máquina do plano gratuito da Oracle Cloud (Always Free), mas vale para qualquer
VPS com Ubuntu.

```
internet ──443/80──▶ caddy ──rede interna do Docker──▶ app:8081 ──▶ mysql:3306
```

- Só o Caddy abre portas para a internet (80 e 443). O app e o MySQL ficam na rede interna do Docker.
- O Caddy pede e renova sozinho o certificado HTTPS do Let's Encrypt e redireciona HTTP para HTTPS.
- O `docker-compose.prod.yml` liga `SERVER_FORWARD_HEADERS_STRATEGY=native`: o limite de tentativas
  passa a contar o IP real de quem acessa (e não o do Caddy), o cookie de sessão sai com `Secure` e
  as respostas trazem o cabeçalho HSTS.

## O que você precisa

- Um servidor Linux (ex.: Ubuntu 24.04) com 4 GB de RAM ou mais e acesso por SSH com chave. A JVM
  pode usar até 75% da memória da máquina e ainda divide o espaço com o MySQL e o Caddy; com 2 GB,
  o sistema pode matar o app ou o banco quando a memória acaba.
- Um nome apontando para o IP **IPv4** do servidor. Um subdomínio grátis do
  [DuckDNS](https://www.duckdns.org/) (ex.: `agendamento.duckdns.org`) serve. O Caddy precisa do
  nome para conseguir o certificado.
- Docker com o Compose **2.24 ou mais novo** (o `docker-compose.prod.yml` usa `!reset`).

## 1. Servidor

1. **Máquina.** Na Oracle Cloud, escolha a região principal no cadastro (ex.: São Paulo). Ela não
   muda depois, e os recursos grátis só existem nela. Crie uma instância Ubuntu 24.04 do tipo
   `VM.Standard.A1.Flex` (1 OCPU e 6 GB entram no Always Free), com a sua chave SSH. Se aparecer
   "Out of capacity", tente mais tarde.
2. **Rede.** Libere as portas 80 e 443 na lista de segurança (security list) da rede. Se puder,
   deixe a 22 aberta só para o seu IP. Se o site não abrir de fora mesmo com as portas liberadas,
   confira o `iptables` do Ubuntu: a imagem da Oracle vem com regras que bloqueiam o que não é SSH.
3. **Sistema.** Instale o Docker e o plugin do Compose
   ([guia oficial](https://docs.docker.com/engine/install/ubuntu/)), ligue as atualizações
   automáticas de segurança (`sudo apt install unattended-upgrades`) e deixe o SSH só com chave
   (`PasswordAuthentication no`).
4. **Endereço.** No DuckDNS, aponte o subdomínio para o IP público IPv4 do servidor. **Não crie
   registro IPv6 (AAAA).** A rede do Docker deste compose é só IPv4: quem chegasse por IPv6 entraria
   com o IP do gateway do Docker, e o limite de tentativas trataria todos esses visitantes como uma
   pessoa só (as senhas erradas de um bloqueariam os outros).

## 2. Aplicação

```bash
git clone https://github.com/engguilhermebraga/agendamento-api.git
cd agendamento-api
cp .env.example .env
chmod 600 .env          # só o seu usuário lê os segredos
```

Preencha o `.env`. Gere os segredos no próprio servidor e guarde uma cópia num gerenciador de senhas:

| Variável | Valor |
|---|---|
| `DB_PASSWORD`, `MYSQL_ROOT_PASSWORD` | `openssl rand -base64 24` (um para cada) |
| `JWT_SECRET` | `openssl rand -base64 64 \| tr -d '\n'` |
| `ADMIN_USERNAME` | um nome que não seja `admin` |
| `ADMIN_PASSWORD` | `openssl rand -base64 24` (12 ou mais caracteres) |
| `DOMINIO` | o endereço público, sem `https://` (ex.: `agendamento.duckdns.org`) |
| `COMPOSE_FILE` | `docker-compose.yml:docker-compose.prod.yml` |

O `COMPOSE_FILE` faz todo `docker compose` deste servidor usar os dois arquivos sem precisar dos
`-f`. Sem ele, um `docker compose up -d` esquecido sobe o app com a 8081 aberta e fora do HTTPS.

Não é preciso definir `SERVER_FORWARD_HEADERS_STRATEGY` nem `AGENDAMENTO_PORTAL_URL_BASE`: o
`docker-compose.prod.yml` já usa `native` e, se o endereço do portal ficar vazio, `https://DOMINIO`. `CORS_ALLOWED_ORIGINS` fica vazia
(painel, portal e Swagger estão no mesmo endereço). As demais variáveis estão explicadas no
`.env.example` e no README.

Suba tudo:

```bash
docker compose config --services   # deve listar caddy, app e mysql (sinal de que o COMPOSE_FILE valeu)
docker compose up -d --build
docker compose logs -f app
```

**Primeira subida:**

- O app espera o MySQL ficar pronto (healthcheck do compose). Com o banco vazio, o Flyway aplica as
  migrations e só depois o Hibernate confere as tabelas. No log devem aparecer
  `Successfully applied 3 migrations` e `Started AgendamentoApiApplication`.
- Se faltar uma variável obrigatória, o compose ou o app dizem qual.
- **O banco precisa estar vazio na primeira vez.** Com `baseline-on-migrate=true`, um banco que já tem
  tabelas mas não tem o histórico do Flyway é marcado como V1 sem rodar a V1, e o app não sobe.
- Nas atualizações seguintes, as migrations novas rodam sozinhas. Por isso uma migration já aplicada
  nunca é editada: toda mudança de esquema é um arquivo novo.

## 3. Conferências depois de subir

Troque `<dominio>` pelo seu endereço.

- `dig +short AAAA <dominio>` não devolve nada (só IPv4; veja o passo 1.4).
- `curl -sI https://<dominio>/web/login` responde `200` com `strict-transport-security`, um
  `content-security-policy: default-src 'self'; script-src 'self'; ...` e um
  `set-cookie: JSESSIONID=...; Secure; HttpOnly; SameSite=Lax`.
- `curl -sI http://<dominio>/web/login` redireciona (`308`) para `https://`.
- `curl -m 5 http://<dominio>:8081/web/login` não responde: o app só é alcançado pelo Caddy.
- `GET https://<dominio>/api/v1/servicos` sem token responde `401` em JSON, e `/h2-console` não abre.
- `https://<dominio>/swagger-ui.html` abre.
- **O IP não pode ser forjado.** Do seu computador, 11 tentativas de login erradas, cada uma com um
  `X-Forwarded-For` inventado:

  ```bash
  for i in $(seq 1 11); do curl -s -o /dev/null -w '%{http_code} ' \
    -H 'Content-Type: application/json' -H "X-Forwarded-For: 203.0.113.$i" \
    -d '{"email":"teste","senha":"errada"}' https://<dominio>/api/v1/auth/login; done
  ```

  Esperado: dez `401` e depois um `429`. O cabeçalho inventado é ignorado e todas as tentativas
  contam para o seu IP. Seu IP fica 15 minutos sem conseguir entrar no login da equipe; faça este
  teste por último.
- **O limite conta o IP certo.** De outra rede (ex.: o celular só no 4G), entre em `/web/login` com o
  admin. Deve entrar normalmente. Se aparecer "Muitas tentativas", o app está contando o IP do proxy.

## 4. Manutenção

Com o `COMPOSE_FILE` no `.env`, os comandos abaixo já usam os dois arquivos.

- **Atualizar a aplicação:** `git pull && docker compose up -d --build`
- **Atualizar as imagens base** de vez em quando, para receber as correções de segurança:

  ```bash
  docker compose pull caddy mysql      # imagens prontas
  docker compose build --pull app      # o JRE da imagem do app (sem --pull, o cache antigo fica)
  docker compose up -d
  ```

- **Backup do banco:** ver [5. Backup fora do servidor](#5-backup-fora-do-servidor).
- Os logs dos containers têm teto (3 arquivos de 10 MB por serviço), para não encher o disco.
- Os limites de tentativa ficam em memória e zeram a cada reinício do app.
- Os certificados do Caddy ficam no volume `caddy-dados`. Não apague esse volume à toa: o
  Let's Encrypt limita quantos certificados um mesmo nome pode pedir por semana.

## 5. Backup fora do servidor

O backup precisa cumprir três coisas: ser **automático**, ficar **fora do servidor** e ter a
**restauração testada**. Um backup no mesmo disco some junto com o servidor (disco, conta
bloqueada, comando errado ou invasão). E um backup que nunca foi restaurado é só uma promessa.

Como funciona:

- Todo dia o cron roda `deploy/backup.sh`. O dump é **cifrado com o `age` antes de tocar o disco**,
  com uma chave pública. Funciona como um cadeado aberto: o servidor consegue fechar, mas só a
  chave privada abre, e ela **nunca vai para o servidor**.
- O arquivo cifrado (`backup-AAAA-MM-DD_HHMMSSZ.sql.gz.age`, hora em UTC) fica numa pasta local,
  com rotação de `BACKUP_DIAS` dias (padrão: 14). O script nunca sobrescreve um backup com o mesmo
  nome: se já existir, sai com erro. Uma cópia vai para um armazenamento externo pelo `rclone`. Se o
  envio falhar, o script sai com erro no log do cron e a cópia local fica.
- Uma vez por mês, na **sua máquina**, `deploy/testar-restauracao.sh` baixa o backup mais recente,
  abre com a chave privada, restaura num MySQL descartável e confere as tabelas e o histórico do
  Flyway. Esse MySQL é apagado no fim.

Proteções do script:

- Com `BACKUP_REMOTO` e sem `BACKUP_CHAVE_PUBLICA`, ele **recusa**, porque backup aberto não sai
  do servidor.
- Sem as duas variáveis, ele funciona como antes (só local, sem cifra) e avisa no log.

> **Perder a chave privada torna todos os backups ilegíveis.** Guarde uma cópia dela fora do
> computador, por exemplo num gerenciador de senhas.

### 5.1 Chaves (na sua máquina)

```bash
sudo apt install age
mkdir -p ~/.config/agendamento
age-keygen -o ~/.config/agendamento/backup-chave.txt   # chave privada: fica só com você
chmod 600 ~/.config/agendamento/backup-chave.txt
age-keygen -y ~/.config/agendamento/backup-chave.txt   # mostra a chave pública (age1...)
```

### 5.2 Armazenamento externo (Object Storage da Oracle)

A cota Always Free da Oracle inclui Object Storage, na mesma conta do servidor. O `rclone` também
fala com AWS S3, Backblaze B2, Google Drive e outros: muda só a configuração do remoto.

1. **Bucket privado:** crie um bucket (ex.: `agendamento-backups`) no compartimento usado pela API
   compatível com S3 (por padrão, o raiz).
2. **Retenção:** crie uma regra de ciclo de vida (*lifecycle*) que apague os objetos com mais de
   30 dias. A regra precisa da política
   `Allow service objectstorage-<região> to manage object-family in tenancy`.
3. **Credencial só de envio** para o servidor: um usuário próprio (ex.: `backup-agendamento`) num
   grupo com uma política que deixe só criar e listar objetos nesse bucket. Assim, quem invadir o
   servidor **não consegue apagar** os backups antigos.

   ```
   Allow group backup-agendamento to manage objects in tenancy where all {target.bucket.name='agendamento-backups', any {request.permission='OBJECT_CREATE', request.permission='OBJECT_INSPECT'}}
   ```

   Gere uma *Customer Secret Key* para esse usuário (é o par chave de acesso + segredo do S3).

No servidor:

```bash
sudo apt install age rclone
rclone config   # n (novo) → nome: oci → tipo: s3 → provider: Other
                # access_key_id e secret_access_key: os da Customer Secret Key
                # region: a do servidor (ex.: sa-saopaulo-1)
                # endpoint: https://<namespace>.compat.objectstorage.<região>.oraclecloud.com
                # Em "Edit advanced config": no_check_bucket = true (a credencial não lista
                # buckets) e no_head = true (não lê o objeto depois de enviar; só cria e lista)
```

O `rclone config` grava o segredo em `~/.config/rclone/rclone.conf`, legível só pelo seu usuário,
e o segredo não fica no histórico do shell. No `.env` do projeto:

```
BACKUP_CHAVE_PUBLICA=age1...
BACKUP_REMOTO=oci:agendamento-backups
```

`BACKUP_CHAVE_PUBLICA` é a chave pública do passo 5.1. Os backups antigos, sem cifra
(`backup-*.sql.gz`), continuam na pasta até a rotação: o script avisa no log enquanto eles existirem.
Apague-os quando a cópia cifrada estiver conferida.

Teste uma vez à mão (`./deploy/backup.sh`) e confira no console da Oracle se o arquivo chegou.
Rode de novo: o segundo envio precisa passar sem erro, porque o script pula o que já está no remoto
(`--ignore-existing`, comparando só pelo nome) e a credencial não sobrescreve nada. Se uma noite o
envio falhar, o backup daquela noite vai junto no envio seguinte.
Esta configuração da Oracle segue a documentação do `rclone` e da Oracle. Os scripts foram
conferidos com um remoto local: valide o envio no primeiro deploy.

### 5.3 Cron (no servidor)

Para rodar todo dia às 3h, no `crontab -e`:

```
0 3 * * * /home/ubuntu/agendamento-api/deploy/backup.sh >> /home/ubuntu/backup-agendamento.log 2>&1
```

Troque o caminho pelo da sua pasta. O script entra sozinho na pasta do projeto e lê as variáveis
`BACKUP_*` do `.env`, sem executar o arquivo. Por isso o cron pode rodar de qualquer lugar.

### 5.4 Teste de restauração (na sua máquina, todo mês)

Na sua máquina, configure um remoto do `rclone` com **leitura** no bucket (a sua própria
credencial, não a do servidor) e rode, na pasta do projeto:

```bash
BACKUP_REMOTO=oci:agendamento-backups ./deploy/testar-restauracao.sh
# ou um arquivo já baixado:
./deploy/testar-restauracao.sh backup-AAAA-MM-DD_HHMMSSZ.sql.gz.age
```

A hora no nome é em UTC (o `Z` no fim): 3h da manhã em Brasília aparece como `060000Z`.

Precisa de `age`, `rclone` e Docker. A chave privada é lida de
`~/.config/agendamento/backup-chave.txt` (ou de `BACKUP_CHAVE_PRIVADA`). A saída mostra quantas
migrations e quantas linhas por tabela voltaram, e termina com `restauração OK`. Chave errada,
arquivo corrompido ou banco sem o histórico do Flyway terminam com erro.

### 5.5 Restaurar em produção

Tudo da sua máquina, na pasta do projeto.

**1. Baixe e confira o backup** antes de mexer no servidor:

```bash
rclone lsf --include 'backup-*.sql.gz.age' oci:agendamento-backups | LC_ALL=C sort | tail -n 5
rclone copy oci:agendamento-backups/backup-AAAA-MM-DD_HHMMSSZ.sql.gz.age .
./deploy/testar-restauracao.sh backup-AAAA-MM-DD_HHMMSSZ.sql.gz.age   # precisa terminar em "restauração OK"
```

O `LC_ALL=C` ordena byte a byte: no idioma da máquina, o `sort` ignora a pontuação e a ordem dos
nomes pode não ser a das datas.

**2. Restaure.** O bloco para o app (para ninguém gravar durante a restauração), confere que ele
parou, restaura por cima do banco e só religa o app se todas as etapas derem certo:

```bash
(
  set -euo pipefail
  servidor=ubuntu@servidor
  arquivo=backup-AAAA-MM-DD_HHMMSSZ.sql.gz.age
  chave=~/.config/agendamento/backup-chave.txt

  ssh "$servidor" 'cd agendamento-api && docker compose stop app'
  ssh "$servidor" 'cd agendamento-api && test -z "$(docker compose ps -q --status running app)"'
  age -d -i "$chave" "$arquivo" | gunzip \
    | ssh "$servidor" "cd agendamento-api && docker compose exec -T mysql sh -c 'MYSQL_PWD=\"\$MYSQL_PASSWORD\" mysql -u\"\$MYSQL_USER\" \"\$MYSQL_DATABASE\"'"
  ssh "$servidor" 'cd agendamento-api && docker compose start app'
  echo "restauração concluída, app religado"
)
```

- Os parênteses rodam o bloco num shell à parte: o `set -e` (parar no primeiro erro) encerra só o
  bloco, não o seu terminal. O `pipefail` faz uma falha do `age` ou do `gunzip` no começo do
  encadeamento contar como erro, e não só a do `mysql` no fim.
- **Se der erro, o app fica parado de propósito**: o banco pode estar restaurado pela metade, e é
  melhor o sistema fora do ar do que gravando num banco inconsistente. Corrija a causa e rode o
  bloco de novo. O dump do `mysqldump` apaga e recria cada tabela, então repetir é seguro.
- O arquivo baixado continua cifrado. Apague-o quando terminar.

O backup é aberto na sua máquina e chega ao servidor já aberto, pelo SSH: a chave privada não vai
para o servidor. Um backup antigo, sem cifra (`.sql.gz`), entra pelo mesmo caminho, com
`gunzip -c` no lugar do `age -d ... | gunzip`.
