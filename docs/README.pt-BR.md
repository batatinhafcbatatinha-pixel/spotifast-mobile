<p align="center">
  <img src="assets/images/logo.svg" alt="" width="88" height="88">
</p>

<h1 align="center">Spotifast Mobile</h1>

<p align="center"><strong>Spotify no seu celular: pequeno, rápido e com o seu tema.</strong><br>
Um cliente nativo para Android, e para iPhone em prévia, com núcleo em Rust.</p>

<p align="center"><a href="../README.md">English</a> | <strong>Português (Brasil)</strong></p>

<p align="center">
  <a href="https://github.com/batatinhafcbatatinha-pixel/spotifast-mobile/releases"><strong>Baixe o APK</strong></a> ·
  <a href="#primeiros-passos">Primeiros passos</a> ·
  <a href="../android/README.md">Compile a partir do código-fonte</a>
</p>

<p align="center">
  <a href="https://github.com/batatinhafcbatatinha-pixel/spotifast-mobile/actions/workflows/android.yml"><img src="https://github.com/batatinhafcbatatinha-pixel/spotifast-mobile/actions/workflows/android.yml/badge.svg" alt="Android build"></a>
  <a href="https://github.com/batatinhafcbatatinha-pixel/spotifast-mobile/actions/workflows/ios.yml"><img src="https://github.com/batatinhafcbatatinha-pixel/spotifast-mobile/actions/workflows/ios.yml/badge.svg" alt="iOS build"></a>
  <a href="https://github.com/batatinhafcbatatinha-pixel/spotifast-mobile/actions/workflows/codeql.yml"><img src="https://github.com/batatinhafcbatatinha-pixel/spotifast-mobile/actions/workflows/codeql.yml/badge.svg" alt="CodeQL"></a>
  <a href="../SECURITY.md#checking-a-download"><img src="https://img.shields.io/badge/build_provenance-attested-2ea44f?logo=github" alt="Build provenance attested"></a>
  <a href="../LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue" alt="MIT license"></a>
</p>

<p align="center">
  <img src="android/now-playing-cyberpunk.jpg" width="200" alt="Tocando agora no tema Cyberpunk">
  <img src="android/songs-filters.jpg" width="200" alt="Músicas Curtidas ordenadas e filtradas, no tema Nord">
</p>

**A reprodução exige Spotify Premium.** O Spotifast Mobile é um app não oficial e
experimental, sem afiliação com o Spotify. Com uma conta grátis, o
[modo grátis](free-mode.md) controla o app do Spotify no celular: o app do
Spotify toca, com os anúncios e os limites da conta grátis.

## Leve onde importa

Medido em um Galaxy S24 Ultra, ao lado do app oficial do Spotify no mesmo
celular.

| | Spotifast Mobile | App oficial do Spotify |
|---|---|---|
| Armazenamento em uso | **14,2 MB** no total (APK de 10,4 MB), e fica por aí | 182 MB do app + 298 MB de cache |
| Memória | **cerca de 120 MB** em uso, com a biblioteca aberta | cerca de 470 MB, em segundo plano |
| Início a frio | **0,14 – 0,25 s** até a biblioteca | não medido |

- **Sem cache crescente.** As músicas são transmitidas e as capas ficam na
  memória, então o armazenamento do app não cresce enquanto você ouve. Os
  arquivos temporários são apagados a cada inicialização.
- **Nativo até o fim.** A reprodução é o
  [librespot](https://github.com/librespot-org/librespot) em Rust, a
  interface é Jetpack Compose; não há web view.
- **Só o que você precisa.** Um APK por arquitetura de celular, sem anúncios e
  sem analytics próprio.

## Deixe com a sua cara

<p align="center">
  <img src="android/now-playing-80s.jpg" width="200" alt="Tocando agora no tema synthwave dos anos 80">
  <img src="android/search-gruvbox.jpg" width="200" alt="Busca no tema Gruvbox">
</p>

Por padrão, o app segue o modo escuro ou claro do celular. Em **⋮ → Tema**
você pode escolher:

- **Escuro, Claro e Preto (AMOLED)**, cada um com seis cores de destaque
- **Dinâmico**: cores tiradas da capa da música em reprodução, no espírito do
  Dribbblish Dynamic e do Lucid
- **Predefinições baseadas em temas populares do Spicetify**: Catppuccin Mocha
  e Latte, Dracula, Nord, Gruvbox, Fluent, Comfy e Throwback
- **Algo diferente**: synthwave dos anos 80, vaporwave dos anos 90, Terminal,
  Cyberpunk, Coffee e Rose. Alguns usam a fonte monoespaçada ou serifada do
  próprio celular, então não acrescentam nada ao download.
- **O seu próprio**: importe um arquivo de tema ou cole um que você copiou, em
  **Crie o seu** na mesma janela.

**Quer um visual que ninguém mais tem?** Veja [como criar ou personalizar o seu
próprio tema](../THEMES.md): é um pequeno arquivo JSON que você pode escrever no
celular, partindo de qualquer tema com um toque, e compartilhar com amigos.
Explore os [temas da comunidade](../themes/) para encontrar prontos, ou adicione
o seu lá em um pull request.

## Tudo o que você ouve, do seu jeito

- **Biblioteca**: Músicas Curtidas, suas playlists e álbuns salvos. Ordene por
  adicionados recentemente, tocados recentemente, nome, criador ou número de
  músicas; mostre só playlists, álbuns ou as que você criou; filtre por nome.
- **Músicas**: ordene por adicionadas recentemente, título, artista, álbum,
  duração ou data de lançamento; filtre por texto, por duração, ou oculte
  músicas explícitas. Uma lista ordenada ou filtrada toca na ordem que você vê.
- **Busca** de músicas, artistas, álbuns e playlists.
- **Estatísticas**: seus artistas, músicas e álbuns mais tocados nos últimos 7
  dias, 4 semanas, 6 meses ou no ano.
- **No seu idioma**: inglês, português, espanhol, francês, alemão ou italiano,
  seguindo a configuração do celular.
- **Reprodução no celular** pelo Spotify Connect: tocar, pausar, pular, avançar
  e voltar, aleatório, repetir e fila. Seu celular aparece como um dispositivo
  Connect que os seus outros apps do Spotify podem controlar, e você pode assumir
  o que está tocando em outro lugar.
- **Toca em segundo plano** com a notificação de mídia do sistema e os controles
  da tela de bloqueio e do Bluetooth. Pausa para chamadas e outros apps, e quando
  os fones são desconectados.

Ainda não: downloads offline (o librespot não suporta), letras, navegação por
podcasts, edição de playlists e navegação no Android Auto.

## Primeiros passos

1. Baixe o APK em
   [Releases](https://github.com/batatinhafcbatatinha-pixel/spotifast-mobile/releases)
   e instale. Na primeira vez, o Android pede que você permita instalações
   vindas do navegador ou do gerenciador de arquivos.
2. Registre o app no Spotify, uma única vez: no
   [painel de desenvolvedor do Spotify](https://developer.spotify.com/dashboard),
   escolha **Create app**, marque **Web API** e adicione o redirect URI
   `http://127.0.0.1:8989/login`. Ele fornece um Client ID. Um Client ID criado
   para o Spotifast desktop também funciona.
3. Cole o Client ID no app e entre com o Spotify.
4. Toque em **Configurar a reprodução aqui** e aprove a reprodução no navegador.

Tudo roda no celular; nenhum computador é necessário depois de instalar.

## É seguro?

- **Construído às claras.** Os APKs de release são compilados a partir do código-fonte
  deste repositório pelo GitHub Actions, não no computador de alguém. Cada um
  leva uma atestação assinada de proveniência do build, para você conferir que
  veio daqui, sem alterações:
  `gh attestation verify spotifast-mobile-<version>.apk -R batatinhafcbatatinha-pixel/spotifast-mobile`
- **Verificado a cada mudança.** O CodeQL analisa o app Kotlin, o núcleo em Rust
  e os workflows; o Dependabot mantém as dependências atualizadas.
- **Fala só com o Spotify.** Nenhum servidor do Spotifast, nenhum analytics,
  nenhum anúncio. Você entra pelo navegador, então o app nunca vê a sua senha.

O [SECURITY.md](../SECURITY.md) traz os detalhes e como relatar um problema.

### Minha conta pode ser banida?

Muito improvável. O Spotifast usa o que o Spotify oferece:

- **Sua biblioteca, busca e estatísticas** vêm da
  [Web API](https://developer.spotify.com/documentation/web-api) oficial do
  Spotify, por meio de um app que você mesmo registra com o seu próprio Client
  ID, dentro dos limites que o Spotify define para ela.
- **A reprodução** usa o [librespot](https://github.com/librespot-org/librespot),
  o player Spotify Connect de código aberto que spotifyd, raspotify e muitos
  alto-falantes e servidores domésticos usam há anos. Ele exige Spotify Premium e
  toca como qualquer outro dispositivo Connect: sem bloqueio de anúncios, sem
  downloads, sem ripping, nada que o Premium já não permita.

O librespot não é um SDK oficial do Spotify, então ninguém de fora do Spotify
pode prometer nada, mas não conhecemos nenhuma conta banida por usá-lo.

## iPhone (prévia)

O mesmo app para iPhone, em SwiftUI sobre o mesmo núcleo em Rust: biblioteca,
busca, ordenação e filtros, estatísticas, temas, reprodução em segundo plano e
controles na tela de bloqueio. **Ele é compilado automaticamente, mas ainda não
foi testado em um iPhone**, então espere arestas e, por favor, relate o que
encontrar.

O iOS só instala apps de fora da App Store por meio de uma ferramenta de
sideloading:

1. Instale o [SideStore](https://sidestore.io) ou o
   [AltStore](https://altstore.io) no seu iPhone.
2. Baixe `spotifast-mobile-ios-<version>.ipa` em
   [Releases](https://github.com/batatinhafcbatatinha-pixel/spotifast-mobile/releases)
   e abra com o SideStore ou o AltStore, que o assina com o seu Apple ID.
3. Configure como no Android (veja [Primeiros passos](#primeiros-passos)).

Com um Apple ID gratuito, a assinatura dura 7 dias; o SideStore a renova pelo
celular. Uma conta paga de desenvolvedor Apple faz durar um ano.

## Como é construído

```
android/
├── core/   Rust: sign-in, Web API, librespot playback (JNI and a C ABI)
└── app/    Kotlin: Compose interface, Media3 session, playback service
ios/        Swift: SwiftUI interface over the same core, built by CI
```

Veja [android/README.md](../android/README.md) para a arquitetura e como
compilar.

## Créditos

O Spotifast Mobile é um fork do [Spotifast](https://github.com/crmne/spotifast),
de Carmine Paolino, o cliente desktop para Linux, macOS e Windows. O núcleo
Android reaproveita o código de sign-in e o librespot com patches dele. Os temas
são inspirados em [Catppuccin](https://github.com/catppuccin/spicetify),
[Dracula](https://github.com/dracula/spicetify),
[Nord](https://github.com/Tetrax-10/Nord-Spotify),
[Gruvify](https://github.com/Skaytacium/Gruvify),
[Fluent](https://github.com/williamckha/spicetify-fluent),
[Comfy](https://github.com/Comfy-Themes/Spicetify),
[Throwback](https://github.com/bluedrift/Spicetify-Throwback),
[Dribbblish Dynamic](https://github.com/JulienMaille/dribbblish-dynamic-theme)
e [Lucid](https://github.com/sanoojes/spicetify-lucid).

Licenciado sob MIT, como o upstream: veja [LICENSE](../LICENSE).
