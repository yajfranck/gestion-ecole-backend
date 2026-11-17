---
paths:
  - "src/main/java/**/*.java"
  - "pom.xml"
---

# Architecture backend

- Garder le monolithe modulaire sous `com.galactique.gestionecole`, organisé par domaines existants ; ne pas copier les packages illustratifs du README.
- Contrôleurs : adaptation HTTP et validation Jakarta ; services `application` : orchestration, transactions et accès ; `domain` : modèles et ports ; `infrastructure/persistence` : JPA et adaptateurs.
- Respecter les exceptions d'organisation existantes, notamment `security/infrastructure/api`. Séparer contrôleurs, DTO records et gestionnaires d'exceptions pour tout nouvel endpoint.
- Injection par constructeur ; dépendances explicites ; DTO plutôt qu'entités JPA dans les contrats REST.
- Placer la transaction sur le cas d'usage qui doit être atomique. Pour les lectures, suivre les conventions `@Transactional(readOnly = true)` existantes.
- Ne pas capturer une exception générique pour masquer une erreur ; traduire les erreurs métier avec les gestionnaires existants et leurs codes HTTP.
- Pour l'argent, suivre les types décimaux et règles d'arrondi existants ; pas de calcul en `double`.
- Limiter les requêtes au périmètre autorisé ; éviter N+1 et chargement de toutes les données pour une pagination. Conserver les conventions de pagination de l'endpoint concerné.
- Ne pas ajouter Lombok, de couche générique, de framework ou de version de dépendance explicite sans besoin justifié. Les versions sont gérées par le parent Spring Boot.
