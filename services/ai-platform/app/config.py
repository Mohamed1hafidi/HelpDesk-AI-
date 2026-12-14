from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="", extra="ignore")

    service_port: int = 8084
    ai_provider: str = "ollama"
    ollama_base_url: str = "http://localhost:11434"
    ollama_model: str = "qwen2.5:3b"
    ai_timeout_seconds: float = 360.0
    a2a_timeout_seconds: float = 420.0
    ai_confidence_threshold: float = 0.65

    helpdesk_core_url: str = "http://localhost:8082"
    internal_service_token: str = "local-dev-only-internal-service-token"

    rabbitmq_url: str = ""
    rabbitmq_host: str = "localhost"
    rabbitmq_port: int = 5672
    rabbitmq_user: str = "helpdesk_mq"
    rabbitmq_password: str = "local_dev_only_password"
    enable_rabbitmq_consumer: bool = True

    postgres_dsn: str = ""
    kb_dir: str = "docs/kb"
    kubernetes_namespace: str = "helpdesk-ai"

    otel_service_name: str = "ai-platform"
    otel_exporter_otlp_traces_endpoint: str = ""
    otel_tracing_sampling_probability: float = 1.0

    def effective_rabbitmq_url(self) -> str:
        if self.rabbitmq_url:
            return self.rabbitmq_url
        return (
            f"amqp://{self.rabbitmq_user}:{self.rabbitmq_password}"
            f"@{self.rabbitmq_host}:{self.rabbitmq_port}/"
        )
