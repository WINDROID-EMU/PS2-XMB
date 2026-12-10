<p align="center">
  <img src="platforms/android/app/src/main/res/drawable-nodpi/ps2_console_icon.png" alt="ARMSX2 XMB Icon" width="128" />
</p>

<h1 align="center">ARMSX2 XMB — Native ARM64 PS2 Emulator for Android</h1>

<p align="center">
  Emulador de PlayStation 2 (PS2) para Android (`arm64-v8a`) baseado no <strong>ARMSX2</strong> / <strong>PCSX2</strong>, com interface estilo <strong>XMB</strong>, suporte a drivers <strong>Turnip</strong>, patches <strong>Widescreen 16:9 por CRC</strong>, <strong>OpenPS2BIOS</strong> integrado e loja com gerenciador de downloads retomáveis.
</p>

---

## Sobre o Projeto

Este projeto é uma edição personalizada do **ARMSX2** (fork ARM64 com recompiladores JIT nativos do **PCSX2**) focada na experiência **XMB** no Android:

- **Núcleo ARM64 JIT Completo**: Recompiladores nativos para EE, VU0/VU1, IOP e VTLB baseados no PCSX2/ARMSX2.
- **Interface XMB**: Navegação rápida por abas (Jogos, Store, Sistema, Configurações) com suporte completo a controle e toque.
- **OpenPS2BIOS como Padrão**: BIOS HLE integrada (`OpenPS2BIOS-0.7.bin`) pronta para uso imediato, mantendo suporte a BIOS externas `.bin`.
- **Widescreen Hacks por CRC**: Banco de patches `patches.zip` ampliado com os códigos de `WINDROID-EMU/PS2-WIDESCREEN`, aplicados automaticamente pelo CRC do jogo ao ativar **Widescreen Hack** no menu in-game ou **Widescreen Patches (16:9)** em *Configurações → Gráficos*.
- **Drivers GPU Customizados (Turnip)**: Instalação direta via arquivo `.zip` ou download online pelo menu *Configurações → Gráficos* usando `libadrenotools`.
- **Store com Downloads Retomáveis**: Suporte a downloads HTTP e BitTorrent (`libtorrent4j`) com persistência ao fechar o aplicativo e extração automática de arquivos `.zip` (removendo o `.zip` após extrair).
- **Lista de Jogos Limpa e Estável**: Identificação oficial pelo GameDB/CRC com cache persistente em disco.

---

## Créditos e Projetos Utilizados

Este projeto só é possível graças ao trabalho incrível dos seguintes projetos e mantenedores:

- **[PCSX2](https://github.com/PCSX2/pcsx2)** — Núcleo emulador de PlayStation 2, GameDB e infraestrutura de patches `.pnach`.
- **[ARMSX2](https://github.com/ARMSX2/ARMSX2)** — Fork ARM64 JIT nativo do PCSX2, arquitetura Android/Vulkan e integração de recursos mobile.
- **[OpenPS2BIOS](https://github.com/PCSX2/pcsx2)** — BIOS HLE de código aberto integrada como padrão.
- **[WINDROID-EMU / PS2-WIDESCREEN](https://github.com/WINDROID-EMU/PS2-WIDESCREEN)** & **[PS2-Widescreen / OPL-Widescreen-Cheats](https://github.com/PS2-Widescreen/OPL-Widescreen-Cheats)** — Coleção de hacks widescreen 16:9 convertidos e indexados por CRC.
- **[libadrenotools](https://github.com/bylaws/libadrenotools)** — Carregamento de drivers Vulkan customizados sem root no Android.
- **Drivers Mesa Turnip / AdrenoTools** — Builds mantidos pela comunidade: [K11MCH1/AdrenoToolsDrivers](https://github.com/K11MCH1/AdrenoToolsDrivers), [MrPurple666/purple-turnip](https://github.com/MrPurple666/purple-turnip), StevenMXZ, PojavLauncherTeam (`freedreno-builder`) e GameHub.
- **[libtorrent4j](https://github.com/aldenml/libtorrent4j)** — Motor BitTorrent embarcado utilizado no gerenciador de downloads da Store.
- **[RetroAchievements (rcheevos)](https://retroachievements.org/)** — Suporte a conquistas na biblioteca e durante a emulação.
- **[ps2-covers](https://github.com/xlenore/ps2-covers)** — Repositório de capas por serial dos jogos de PS2.

---

## Compilação e Release Automática (GitHub Actions)

O workflow [`.github/workflows/release.yml`](.github/workflows/release.yml) compila automaticamente o APK de release (`assembleGithubRelease`) e publica uma Release no GitHub com o artefato `ARMSX2-XMB-arm64-v8a-release.apk`:

- **Automático**: ao enviar uma tag no formato `v*` (ex.: `git tag v2.6.1 && git push origin v2.6.1`).
- **Manual**: pela aba **Actions → Build and Publish Android Release → Run workflow**.
- **Assinatura opcional**: se os secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` e `KEY_PASSWORD` estiverem configurados no repositório, o APK é assinado com a sua keystore; caso contrário, usa a assinatura debug padrão do projeto para permitir instalação direta.

### Compilação Local (Android)

```bash
cd platforms/android
./gradlew assembleGithubRelease
```

---

## Licença

Distribuído sob os termos da licença **GPLv3**. Consulte [`COPYING.GPLv3`](COPYING.GPLv3) para mais detalhes.
