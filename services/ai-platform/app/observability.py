from __future__ import annotations

import logging

from opentelemetry import trace
from opentelemetry.exporter.otlp.proto.http.trace_exporter import OTLPSpanExporter
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor
from opentelemetry.instrumentation.httpx import HTTPXClientInstrumentor
from opentelemetry.sdk.resources import Resource
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import BatchSpanProcessor
from opentelemetry.sdk.trace.sampling import ParentBased, TraceIdRatioBased
from prometheus_fastapi_instrumentator import Instrumentator

logger = logging.getLogger(__name__)


def configure_observability(
    app,
    *,
    service_name: str,
    traces_endpoint: str,
    sample_ratio: float = 1.0,
) -> bool:
    """Expose Prometheus metrics and, when configured, OTLP traces.

    Tracing stays opt-in so unit tests and local runs do not attempt to reach a
    collector; Prometheus metrics are always available on /metrics.
    """

    Instrumentator().instrument(app).expose(app, endpoint="/metrics", include_in_schema=False)

    if not traces_endpoint:
        logger.info("OTLP tracing disabled (no traces endpoint configured)")
        return False

    resource = Resource.create({"service.name": service_name})
    provider = TracerProvider(
        resource=resource,
        sampler=ParentBased(TraceIdRatioBased(sample_ratio)),
    )
    provider.add_span_processor(BatchSpanProcessor(OTLPSpanExporter(endpoint=traces_endpoint)))
    trace.set_tracer_provider(provider)

    FastAPIInstrumentor.instrument_app(
        app,
        tracer_provider=provider,
        excluded_urls="health,metrics",
    )
    HTTPXClientInstrumentor().instrument(tracer_provider=provider)

    logger.info(
        "OTLP tracing enabled service=%s endpoint=%s sample_ratio=%s",
        service_name,
        traces_endpoint,
        sample_ratio,
    )
    return True
