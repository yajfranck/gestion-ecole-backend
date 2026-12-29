// Même structure que le front : checkout unique, puis stash/unstash entre agents.
// Agent de checkout : built-in par défaut, avec Git et accès au dépôt.
// Agent java21 : JDK 21 installé (JAVA_HOME ou PATH), curl/wget pour Maven ; Git inutile.
// Agent docker : Docker, tar, gzip et client SSH/SCP ; Git et Java inutiles.
// Job Multibranch Pipeline ; déploiement de toutes les branches, hors pull requests.
// Credentials : backend-deploy-ssh (clé SSH), backend-known-hosts (known_hosts vérifié).
// Le serveur reçoit une archive .tar.gz ; aucun conteneur n'est démarré.
// Le serveur ne conserve que les KEEP_ARCHIVES dernières archives : la purge est
// faite par le pipeline, car buildDiscarder ne nettoie que Jenkins, pas la cible.
// Le compte de déploiement doit donc pouvoir supprimer dans DEPLOY_PATH.
pipeline {
    agent none

    options {
        skipDefaultCheckout(true)
        disableConcurrentBuilds()
        timestamps()
        timeout(time: 30, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '10'))
    }

    parameters {
        string(name: 'CHECKOUT_AGENT', defaultValue: 'built-in', description: 'Nœud disposant de Git pour le checkout ; contrôleur par défaut.')
    }

    environment {
        CI = 'true'
        IMAGE_NAME = 'gestion-ecole-api'
        DEPLOY_HOST = '77.216.209.118'
        DEPLOY_PATH = '/opt/gestion-ecole/images/backend'
        // Nombre d'archives conservées sur le serveur : la dernière publiée suffit,
        // le retour arrière reposant sur l'image précédente conservée par
        // deploy-backend.sh, qui applique la même règle à chaque déploiement.
        KEEP_ARCHIVES = '2'
    }

    stages {
        stage('checkout') {
            agent { label "${params.CHECKOUT_AGENT ?: 'built-in'}" }
            steps {
                deleteDir()
                script {
                    def sources = checkout scm
                    if (!sources.GIT_COMMIT) {
                        error('Le checkout doit fournir le commit Git construit.')
                    }
                    if (!fileExists('pom.xml') || !fileExists('mvnw') || !fileExists('Dockerfile')) {
                        error('pom.xml, mvnw et Dockerfile sont requis.')
                    }
                    def version = "${sources.GIT_COMMIT.take(12)}-${env.BUILD_NUMBER}"
                    env.RELEASE_IMAGE = "${env.IMAGE_NAME}:${version}"
                    env.IMAGE_ARCHIVE = "${env.IMAGE_NAME}-${version}.tar"
                }
                // Chaque agent a son workspace : seules les sources utiles sont transportées.
                stash name: 'sources-backend', includes: 'Dockerfile,pom.xml,mvnw,.mvn/**,src/**'
            }
            post {
                always {
                    deleteDir()
                }
            }
        }

        stage('build') {
            agent { label 'java21' }
            steps {
                deleteDir()
                unstash 'sources-backend'
                sh '''
                    java_command=java
                    if [ -n "${JAVA_HOME:-}" ]; then java_command="$JAVA_HOME/bin/java"; fi
                    java_version=$("$java_command" -XshowSettings:properties -version 2>&1 | sed -n 's/^[[:space:]]*java.specification.version = //p')
                    if [ "$java_version" != 21 ]; then
                        echo "Java 21 requis sur l’agent java21 ; version détectée : $java_version. Vérifier JAVA_HOME et PATH." >&2
                        exit 1
                    fi
                    "$java_command" -version
                '''
                // Les tests sont compilés et exécutés dans l’étape test : maven.test.skip évite
                // de les compiler aussi ici, contrairement à skipTests. Le workspace est déjà vide.
                sh 'sh mvnw --batch-mode --no-transfer-progress package -Dmaven.test.skip=true'
                sh 'test -f target/gestion-ecole-*.jar'
                stash name: 'backend', includes: 'Dockerfile,target/gestion-ecole-*.jar'
            }
            post {
                always {
                    deleteDir()
                }
            }
        }

        stage('test') {
            agent { label 'java21' }
            environment {
                SPRING_MAIL_PASSWORD = 'ci-only'
                INVITATION_SCHEME = 'http'
                INVITATION_HOST = 'localhost'
                INVITATION_PORT = '4200'
            }
            steps {
                deleteDir()
                unstash 'sources-backend'
                sh '''
                    java_command=java
                    if [ -n "${JAVA_HOME:-}" ]; then java_command="$JAVA_HOME/bin/java"; fi
                    java_version=$("$java_command" -XshowSettings:properties -version 2>&1 | sed -n 's/^[[:space:]]*java.specification.version = //p')
                    if [ "$java_version" != 21 ]; then
                        echo "Java 21 requis sur l’agent java21 ; version détectée : $java_version. Vérifier JAVA_HOME et PATH." >&2
                        exit 1
                    fi
                    "$java_command" -version
                '''
                // Une nouvelle allocation peut viser un autre workspace ou un autre agent.
                // Le profil Maven local fournit H2 aux tests de ce workspace.
                sh 'sh mvnw --batch-mode --no-transfer-progress -Plocal test'
            }
            post {
                always {
                    junit 'target/surefire-reports/TEST-*.xml'
                    deleteDir()
                }
            }
        }

        stage('deploy') {
            agent { label 'docker' }
            when {
                beforeAgent true
                not { changeRequest() }
            }
            steps {
                deleteDir()
                unstash 'backend'
                script {
                    if (!(env.DEPLOY_HOST ==~ /[a-zA-Z0-9][a-zA-Z0-9.-]*/)
                        || !(env.DEPLOY_PATH ==~ /\/[a-zA-Z0-9_\/.\-]+/)
                        || env.DEPLOY_PATH.contains('..')) {
                        error('Renseigner les constantes DEPLOY_HOST et DEPLOY_PATH dans le bloc environment du Jenkinsfile.')
                    }
                    // Une valeur vide, non entière ou nulle donnerait « tail -n +1 », donc la
                    // suppression de toutes les archives, y compris celle de ce build.
                    // Au moins une archive doit survivre à la purge.
                    if (!(env.KEEP_ARCHIVES ==~ /[0-9]+/) || (env.KEEP_ARCHIVES as Integer) < 1) {
                        error("KEEP_ARCHIVES doit être un entier supérieur ou égal à 1 ; valeur lue : ${env.KEEP_ARCHIVES}")
                    }
                }
                // Le contexte contient uniquement le Dockerfile et le JAR construit.
                sh 'docker build --pull -t "$RELEASE_IMAGE" .'
                withCredentials([
                    sshUserPrivateKey(credentialsId: 'backend-deploy-ssh', keyFileVariable: 'SSH_KEY', usernameVariable: 'SSH_USER'),
                    file(credentialsId: 'backend-known-hosts', variable: 'SSH_KNOWN_HOSTS')
                ]) {
                    sh '''
                        set +x
                        set -eu
                        docker save --output "$IMAGE_ARCHIVE" "$RELEASE_IMAGE"
                        gzip -f "$IMAGE_ARCHIVE"
                        ssh_run() {
                            ssh -i "$SSH_KEY" -o BatchMode=yes -o IdentitiesOnly=yes \
                                -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$SSH_KNOWN_HOSTS" \
                                -o ConnectTimeout=15 "$SSH_USER@$DEPLOY_HOST" "$@"
                        }
                        ssh_run "mkdir -p '$DEPLOY_PATH'"
                        scp -i "$SSH_KEY" -o BatchMode=yes -o IdentitiesOnly=yes \
                            -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$SSH_KNOWN_HOSTS" \
                            -o ConnectTimeout=15 "${IMAGE_ARCHIVE}.gz" \
                            "$SSH_USER@$DEPLOY_HOST:$DEPLOY_PATH/${IMAGE_ARCHIVE}.gz.part"
                        # Rendre l'archive disponible uniquement après le transfert complet.
                        ssh_run "mv '$DEPLOY_PATH/${IMAGE_ARCHIVE}.gz.part' '$DEPLOY_PATH/${IMAGE_ARCHIVE}.gz'"

                        # Purge après publication : une archive n'est supprimée qu'une fois la
                        # nouvelle disponible, donc un transfert échoué ne retire jamais rien.
                        # Tri par date de dépôt, car le sha de commit n'est pas chronologique ;
                        # l'archive de ce build est la plus récente et reste donc conservée.
                        # Le motif ne prend que « .tar.gz » : les transferts en cours, suffixés
                        # « .part », et les autres fichiers du répertoire sont hors de portée.
                        # Les noms viennent de ce pipeline (nom d'image, sha hexadécimal, numéro
                        # de build) : sans espace ni retour à la ligne, le découpage est sûr ici.
                        stale_archives=$(ssh_run "ls -1t '$DEPLOY_PATH/$IMAGE_NAME'-*.tar.gz 2>/dev/null | tail -n +$((KEEP_ARCHIVES + 1))")
                        if [ -z "$stale_archives" ]; then
                            echo "Purge : au plus $KEEP_ARCHIVES archives sur $DEPLOY_HOST, rien à supprimer."
                        else
                            echo "Purge des archives excédentaires sur $DEPLOY_HOST :"
                            printf '%s\n' "$stale_archives"
                            quoted_archives=""
                            for stale_archive in $stale_archives; do
                                quoted_archives="$quoted_archives '$stale_archive'"
                            done
                            ssh_run "rm -f --$quoted_archives"
                        fi

                        # Un transfert interrompu laisse un « .part » orphelin. Au-delà d'un
                        # jour, aucun transfert en cours ne peut être concerné.
                        ssh_run "find '$DEPLOY_PATH' -maxdepth 1 -type f -name '*.tar.gz.part' -mtime +1 -delete"
                    '''
                }
            }
            post {
                always {
                    script {
                        if (env.RELEASE_IMAGE) {
                            sh 'docker image rm "$RELEASE_IMAGE" >/dev/null 2>&1 || true'
                        }
                    }
                    deleteDir()
                }
            }
        }
    }
}
