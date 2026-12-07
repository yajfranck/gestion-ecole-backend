// Même structure que le front : checkout unique, puis stash/unstash entre agents.
// Agent de checkout : built-in par défaut, avec Git et accès au dépôt.
// Agent java21 : JDK 21 installé (JAVA_HOME ou PATH), curl/wget pour Maven ; Git inutile.
// Agent docker : Docker, tar, gzip et client SSH/SCP ; Git et Java inutiles.
// Job Multibranch Pipeline ; adapter 'main' si la branche de livraison diffère.
// Credentials : backend-deploy-ssh (clé SSH), backend-known-hosts (known_hosts vérifié).
// Le serveur reçoit une archive .tar.gz ; aucun conteneur n'est démarré.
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
        string(name: 'DEPLOY_HOST', defaultValue: '', description: 'Nom DNS ou IPv4 du serveur Linux.')
        string(name: 'DEPLOY_PATH', defaultValue: '/opt/gestion-ecole/images', description: 'Répertoire serveur dans lequel déposer l’image Docker compressée.')
    }

    environment {
        CI = 'true'
        IMAGE_NAME = 'gestion-ecole-api'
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
                // Les tests sont exécutés séparément dans l’étape test.
                sh 'sh mvnw --batch-mode --no-transfer-progress clean package -DskipTests'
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
                allOf {
                    branch 'main'
                    not { changeRequest() }
                }
            }
            steps {
                deleteDir()
                unstash 'backend'
                script {
                    if (!(params.DEPLOY_HOST ==~ /[a-zA-Z0-9][a-zA-Z0-9.-]*/)
                        || !(params.DEPLOY_PATH ==~ /\/[a-zA-Z0-9_\/.\-]+/)
                        || params.DEPLOY_PATH.contains('..')) {
                        error('Renseigner DEPLOY_HOST et un DEPLOY_PATH absolu sans espace ni ..')
                    }
                }
                // Le contexte contient uniquement le Dockerfile et le JAR construit.
                sh 'docker build --pull -t "$RELEASE_IMAGE" .'
                withCredentials([
                    sshUserPrivateKey(credentialsId: 'backend-deploy-ssh', keyFileVariable: 'SSH_KEY', usernameVariable: 'SSH_USER'),
                    file(credentialsId: 'backend-known-hosts', variable: 'SSH_KNOWN_HOSTS')
                ]) {
                    withEnv(["DEPLOY_HOST=${params.DEPLOY_HOST}", "DEPLOY_PATH=${params.DEPLOY_PATH}"]) {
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
                        '''
                    }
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
