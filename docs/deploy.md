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

- **Backup do banco:** `./deploy/backup.sh` grava `backup-AAAA-MM-DD_HHMM.sql.gz` em
  `~/backups-agendamento` (ou na pasta passada como argumento), legível só pelo seu usuário, e apaga
  os com mais de 14 dias (`BACKUP_DIAS`). Se o dump falhar, o script sai com erro e não deixa arquivo
  pela metade. Para rodar todo dia às 3h, no `crontab -e`:

  ```
  0 3 * * * /home/ubuntu/agendamento-api/deploy/backup.sh >> /home/ubuntu/backup-agendamento.log 2>&1
  ```

  Troque o caminho pelo da sua pasta. O script entra sozinho na pasta do projeto, então o cron pode
  rodar de qualquer lugar. O backup fica no mesmo disco do servidor: com dados reais de clientes,
  leve uma cópia cifrada para fora da máquina (ex.: `gpg` ou `age` e um armazenamento externo).
- **Restaurar um backup:**
  `gunzip -c backup-....sql.gz | docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u"$MYSQL_USER" "$MYSQL_DATABASE"'`
- Os logs dos containers têm teto (3 arquivos de 10 MB por serviço), para não encher o disco.
- Os limites de tentativa ficam em memória e zeram a cada reinício do app.
- Os certificados do Caddy ficam no volume `caddy-dados`. Não apague esse volume à toa: o
  Let's Encrypt limita quantos certificados um mesmo nome pode pedir por semana.
