# SérieTrack

Aplicação Android pessoal para acompanhar séries e filmes (estilo TV Time / JustWatch), com tema escuro.

- **Versão:** 2.0.2 (versionCode 4)
- **Pacote:** `pt.rogerio.serietrack`
- **Android mínimo:** 7.0 (API 24) · **Alvo:** Android 14 (API 34)
- **Linguagem:** Java, sem bibliotecas externas
- **Fontes de dados:** TVmaze (séries) e iTunes Search (filmes), ambas sem chave de API

## Instalação (fonte única)

Instalar **sempre** o APK publicado em *Releases* deste repositório, assinado com a chave de release (CN=Rogerio Duarte). Assim, qualquer versão nova instala-se por cima da anterior e, num telemóvel novo, basta instalar a versão mais recente — não é preciso passar por versões antigas.

- **Telemóvel novo:** instalar o APK mais recente de *Releases* → abrir → «Já uso noutro dispositivo» → escolher `SerieTrack_sync.json` no Google Drive.
- **Atualizar:** instalar o APK mais recente de *Releases* por cima; os dados mantêm-se.
- **Não usar** APK assinados com outra chave (ex.: o APK 2.0.1 com CN=SerieTrack, compilado fora do GitHub). Se estiver instalado, fazer uma única vez: confirmar a sincronização Google Drive (ou exportar a cópia de segurança) → desinstalar → instalar o APK de *Releases* → restaurar.

## Estrutura

| Ficheiro | Função |
|---|---|
| `MainActivity.java` | Ecrã principal, separadores, listas e interface |
| `ShowDetail.java` / `MovieDetail.java` | Detalhe de série e de filme |
| `SearchScreen.java` | Pesquisa |
| `PlaylistDetail.java` | Listas personalizadas |
| `Store.java` | Dados locais (séries, filmes, episódios vistos, listas) |
| `Api.java` | Pedidos à TVmaze e ao iTunes |
| `SyncManager.java` | Sincronização através de um ficheiro JSON escolhido pelo utilizador |
| `Notifier.java`, `CheckJobService.java`, `BootReceiver.java` | Notificações de estreias e novos episódios |
| `ImageLoader.java`, `IconView.java` | Imagens e ícones |

## Compilar

Abrir a pasta no Android Studio e escolher **Build > Build APK(s)**.

## Assinatura de release

O APK de release é assinado sempre com a mesma chave, para que as atualizações se instalem por cima da versão anterior. A keystore **nunca** é guardada no repositório (`*.jks`, `*.keystore` e `keystore.properties` estão no `.gitignore`).

1. Criar a keystore uma única vez, numa pasta fora do projeto, e guardar uma cópia de segurança (sem ela não é possível publicar atualizações):

   ```bash
   keytool -genkeypair -v -keystore ~/keystores/serietrack-release.jks \
     -alias serietrack -keyalg RSA -keysize 4096 -validity 10000
   ```

2. **Compilação local:** copiar `keystore.properties.example` para `keystore.properties`, preencher e executar `./gradlew assembleRelease`. O APK fica em `app/build/outputs/apk/release/app-release.apk`.

3. **GitHub Actions:** em *Settings > Environments*, criar o Environment `release`, limitado ao ramo `main` e às etiquetas `v*`, e criar nele (não ao nível do repositório) os secrets:

   | Secret | Conteúdo |
   |---|---|
   | `SERIETRACK_KEYSTORE_BASE64` | Keystore em Base64 (`base64 -w0 ~/keystores/serietrack-release.jks`) |
   | `SERIETRACK_KEYSTORE_PASSWORD` | Palavra-passe da keystore |
   | `SERIETRACK_KEY_ALIAS` | Alias da chave (ex.: `serietrack`) |
   | `SERIETRACK_KEY_PASSWORD` | Palavra-passe da chave |

   No Windows (PowerShell), o Base64 da keystore pode ser copiado para a área de transferência com:

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\caminho\serietrack-release.jks")) | Set-Clipboard
   ```

## Compilação automática (GitHub Actions)

O workflow `.github/workflows/build-apk.yml` compila o APK a cada *push*, *pull request* ou execução manual (*Actions > Compilar APK > Run workflow*), em três *jobs*: `build` (sem segredos), `sign` (só em `main` e etiquetas `v*`) e `publish` (só em etiquetas `v*`).

- **Download:** abrir a execução em *Actions* e descarregar o artefacto `SerieTrack-<versão>-<n.º>` (disponível 30 dias).
- **Em `main` e etiquetas `v*`:** gera `SerieTrack-<versão>.apk`, assinado com a chave de release. Se faltar algum secret, a execução falha. (O artefacto `unsigned-<n.º>` é intermédio e não se instala.)
- **Nos restantes ramos e em *pull requests*:** gera `SerieTrack-<versão>-debug.apk` (instalável, mas com chave temporária, pelo que não atualiza uma instalação de release).
- **Tags `v*`** (ex.: `v2.0.1`): o APK assinado é também publicado em *Releases*.

## Regras de trabalho

- Cada alteração segue *branch* → *pull request* → *merge* e é registada também na página do projeto no Notion.
- Nova versão: aumentar `versionCode` e `versionName` em `app/build.gradle` e criar a tag `v*`, que publica o APK assinado em *Releases*.
- O APK oficial é apenas o de *Releases*. Não distribuir APK compilados fora do GitHub: têm outra chave e impedem a atualização por cima.
- Palavras-passe e chaves nunca são pedidas, aceites nem guardadas no repositório; a chave de release fica apenas nos *secrets* do GitHub e na cópia de segurança do Rogério.
- Os commits usam o endereço anónimo do GitHub, nunca endereços de email pessoais.

## Origem do código

Código-fonte original da versão 2.0.1 (com comentários), escrito com o Claude. Substitui, a 08/11/2026, a versão reconstruída a partir do APK em 19/10/2026. O funcionamento da app é idêntico.

Este repositório público começou a 30/11/2026 com um histórico novo. O histórico de desenvolvimento anterior está guardado num repositório privado de arquivo.

## Histórico de versões

| Versão | Data | Alterações |
|---|---|---|
| 1.0 | 18/10/2026 | Séries favoritas, episódios vistos, calendário, notificações, modo escuro. |
| 2.0 | 18/10/2026 | Página inicial nova, filmes, listas, temporadas vistas em bloco, sincronização Google Drive, boas-vindas. |
| 2.0.1 | 18/10/2026 | Correção do fecho inesperado no detalhe da série (conflito de etiquetas no carregador de imagens). |
| 2.0.2 | 10/12/2026 | Fluidez: os dados passam a ser gravados e lidos em segundo plano (uma só gravação para alterações seguidas), sem bloquear a interface; ligação ao Google Drive fora da thread principal. |

Documentação do projeto: página «SérieTrack — App Android de séries e filmes» no Notion.
