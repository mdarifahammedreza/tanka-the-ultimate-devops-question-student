from pydantic import Field
from pydantic_settings import BaseSettings


class Settings(BaseSettings):
    """Env-only config; missing required values raise at startup."""

    internal_token: str = Field(min_length=1)
    mongo_url: str = Field(min_length=1)
    log_level: str = "info"
    grpc_port: int = 50051
    http_port: int = 8080
    mongo_db: str = "fraud"
    shutdown_grace_seconds: float = 10.0
