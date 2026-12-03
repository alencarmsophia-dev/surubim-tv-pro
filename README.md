# Surubim TV (Android TV & Fire TV)

App nativo em Android/Java com **Media3 ExoPlayer** e **SQLite** em streaming, feito para TVs com pouca RAM e armazenamento (Fire TV Stick, Android TV e TV Box).

- Consome o mesmo backend `surubim-online` (`/api/login`, `/api/version`, `/api/refresh`).
- Ignora o molde HTML e baixa apenas `catalog.ndjson.gz` em streaming direto para SQLite (< 15 MB de RAM).
- Decodificação por hardware com buffer limitado a 16 MB e cache de capas `RGB_565` (12 MB RAM / 35 MB disco).
- Compilação automática via GitHub Actions (`Build TV APK`).

---

### Desenvolvimento & Design

**Júlio Design & Web** (`@JulioDesignWeb`) — *Sua ideia, nosso trabalho.*  
Especialista em sistemas web, aplicativos, Landing Pages e design de alta conversão.

- **Site Oficial:** https://surubim-online.vercel.app
- **Quem Somos:** https://surubim-online.vercel.app/quem-somos
- **WhatsApp:** [+55 98 9140-6415](https://wa.me/559891406415)

© 2026 Sistema SURUBIM · Desenvolvido por Júlio Design & Web. Todos os direitos reservados.
