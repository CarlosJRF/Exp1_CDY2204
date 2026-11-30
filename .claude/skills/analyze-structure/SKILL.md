---
name: analyze-structure
description: Analiza la estructura completa de un proyecto, su stack tecnológico, arquitectura, puntos de entrada y dependencias. Úsala cuando el usuario pida entender o mapear el código base.
---
Analiza la estructura de este proyecto siguiendo estos pasos:
1. Lista el árbol de directorios principales ignorando carpetas de dependencias (node_modules, .git, venv, dist, etc.).
2. Identifica el stack tecnológico (lenguajes, frameworks, gestor de paquetes) leyendo archivos como package.json, pyproject.toml, Cargo.toml, go.mod o similares.
3. Localiza los puntos de entrada principales de la aplicación y explica el flujo de ejecución.
4. Resume la arquitectura general (ej. MVC, microservicios, monolito, capas) y señala posibles mejoras o deuda técnica evidente.
