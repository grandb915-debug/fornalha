# Fornalha

App pessoal de disciplina diária com o Comandante Fornalha.

- `web/index.html`: o app inteiro (uma página). O app Android baixa este arquivo a cada abertura, então mudanças aqui chegam ao celular sem reinstalar.
- `android/`: casca Android (WebView) que lê passos, sono e calorias do Health Connect (Samsung Health / Galaxy Fit 3).
- O APK é compilado pelo GitHub Actions a cada mudança em `android/` e publicado em Releases.

Baixar: https://github.com/grandb915-debug/fornalha/releases/latest/download/Fornalha.apk
