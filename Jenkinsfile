pipeline {
    agent any

    options {
        timestamps()
        disableConcurrentBuilds()
        timeout(time: 45, unit: 'MINUTES')
    }

    environment {
        IMAGE_TAG = "ci-${env.BUILD_NUMBER}"
        DOCKER_BUILDKIT = "1"
    }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
            }
        }

        stage('Backend tests') {
            steps {
                dir('services/helpdesk-core') {
                    sh 'mvn -B test'
                }
                dir('services/api-gateway') {
                    sh 'mvn -B test'
                }
                dir('services/notification-service') {
                    sh 'mvn -B test'
                }
            }
        }

        stage('Frontend tests') {
            steps {
                dir('frontend/nextjs-app') {
                    sh 'npm ci'
                    sh 'npm run check && npm run typecheck'
                    sh 'npm test'
                    sh 'npm run build'
                }
            }
        }

        stage('AI platform tests') {
            steps {
                sh 'python3 -m venv .ci-ai-venv'
                sh '. .ci-ai-venv/bin/activate && pip install --no-cache-dir -r services/ai-platform/requirements.txt && python -m pytest -q services/ai-platform'
            }
        }

        stage('Build images') {
            steps {
                sh 'docker build -t helpdesk/helpdesk-core:${IMAGE_TAG} services/helpdesk-core'
                sh 'docker build -t helpdesk/api-gateway:${IMAGE_TAG} services/api-gateway'
                sh 'docker build -t helpdesk/notification-service:${IMAGE_TAG} services/notification-service'
                sh 'docker build -t helpdesk/ai-platform:${IMAGE_TAG} services/ai-platform'
                sh 'docker build --build-arg NEXT_PUBLIC_API_URL=http://helpdesk.local -t helpdesk/frontend:${IMAGE_TAG} frontend/nextjs-app'
            }
        }

        stage('Kubernetes smoke') {
            when {
                expression { env.SMOKE_BASE_URL != null && env.SMOKE_BASE_URL.trim() != '' }
            }
            steps {
                sh 'mvn -B -f tests/acceptance/pom.xml test -Dapp.baseUrl=${SMOKE_BASE_URL} -Dapp.hostHeader=${SMOKE_HOST_HEADER}'
            }
        }
    }

    post {
        always {
            junit allowEmptyResults: true, testResults: '**/target/surefire-reports/*.xml'
            archiveArtifacts artifacts: '**/target/cucumber-report/**', allowEmptyArchive: true
        }
        cleanup {
            sh 'rm -rf .ci-ai-venv'
        }
    }
}
