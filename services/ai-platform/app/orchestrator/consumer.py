from __future__ import annotations

import asyncio
import json
import logging

import aio_pika

from app.config import Settings
from app.orchestrator.workflow import HelpdeskAiOrchestrator
from app.persistence.execution_store import ExecutionStore

logger = logging.getLogger("ai-platform.consumer")


class RabbitMqAiConsumer:
    def __init__(
        self,
        settings: Settings,
        orchestrator: HelpdeskAiOrchestrator,
        store: ExecutionStore,
    ) -> None:
        self.settings = settings
        self.orchestrator = orchestrator
        self.store = store
        self._task: asyncio.Task | None = None
        self._stop_event = asyncio.Event()

    async def start(self) -> None:
        if not self.settings.enable_rabbitmq_consumer:
            return
        self._task = asyncio.create_task(self._consume_loop())

    async def stop(self) -> None:
        self._stop_event.set()
        if self._task:
            self._task.cancel()
            try:
                await self._task
            except asyncio.CancelledError:
                pass

    async def _consume_loop(self) -> None:
        while not self._stop_event.is_set():
            try:
                connection = await aio_pika.connect_robust(self.settings.effective_rabbitmq_url())
                async with connection:
                    channel = await connection.channel()
                    await channel.set_qos(prefetch_count=2)

                    triage_queue = await channel.declare_queue(
                        "ai.triage.queue",
                        durable=True,
                        arguments={
                            "x-dead-letter-exchange": "helpdesk.dlx",
                            "x-dead-letter-routing-key": "ai.triage.dlq",
                        },
                    )
                    diag_queue = await channel.declare_queue(
                        "ai.diagnostic.queue",
                        durable=True,
                        arguments={
                            "x-dead-letter-exchange": "helpdesk.dlx",
                            "x-dead-letter-routing-key": "ai.triage.dlq",
                        },
                    )

                    await triage_queue.consume(self._handle_triage_message)
                    await diag_queue.consume(self._handle_diagnostic_message)
                    logger.info("Connected to RabbitMQ queues ai.triage.queue and ai.diagnostic.queue")
                    await self._stop_event.wait()
            except asyncio.CancelledError:
                break
            except Exception as exc:
                logger.warning("RabbitMQ connection failed (%s); retrying in 5s", exc)
                await asyncio.sleep(5)

    async def _handle_triage_message(self, message: aio_pika.IncomingMessage) -> None:
        event_id = message.message_id or ""
        if self.store.is_event_processed(event_id):
            await message.ack()
            return
        try:
            payload = json.loads(message.body.decode("utf-8"))
            ticket_id = payload["ticketId"]
            title = payload["title"]
            description = payload.get("description", title)
        except Exception:
            await message.nack(requeue=False)  # Route malformed message to DLQ
            return

        try:
            await self.orchestrator.run_triage_and_assignment(
                ticket_id=ticket_id,
                title=title,
                description=description,
                trace_id=event_id,
            )
        except Exception:
            logger.exception("Triage processing failed for event %s", event_id)
            await message.nack(requeue=False)  # Route failed message to DLQ
            return
        self.store.mark_event_processed(event_id)
        await message.ack()

    async def _handle_diagnostic_message(self, message: aio_pika.IncomingMessage) -> None:
        event_id = message.message_id or ""
        if self.store.is_event_processed(event_id):
            await message.ack()
            return
        try:
            payload = json.loads(message.body.decode("utf-8"))
            ticket_id = payload["ticketId"]
            title = payload["title"]
            description = payload.get("description", title)
            category = payload.get("categoryCode", "OTHER")
        except Exception:
            await message.nack(requeue=False)
            return

        try:
            await self.orchestrator.run_diagnostic(
                ticket_id=ticket_id,
                title=title,
                description=description,
                category=category,
                trace_id=event_id,
            )
        except Exception:
            logger.exception("Diagnostic processing failed for event %s", event_id)
            await message.nack(requeue=False)
            return
        self.store.mark_event_processed(event_id)
        await message.ack()
