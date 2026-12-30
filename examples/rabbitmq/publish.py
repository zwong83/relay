"""Publish one Relay v1 notification from stdin with a standard AMQP client."""

import asyncio
import json
import os
import sys
import re

import aio_pika


async def main():
    body = sys.stdin.buffer.read(256_001)
    if len(body) > 256_000:
        raise SystemExit("Notification exceeds 256,000 bytes")
    json.loads(body.decode("utf-8"))
    application = os.environ["RELAY_APP_ID"]
    if not re.fullmatch(r"[a-z0-9]+(?:-[a-z0-9]+)*", application):
        raise SystemExit("Use the application ID from Notification Studio")
    connection = await aio_pika.connect(os.environ["RELAY_AMQP_URL"], timeout=10)
    async with connection:
        channel = await connection.channel(publisher_confirms=True, on_return_raises=True)
        # The write-only publisher cannot declare or inspect exchanges.
        exchange = await channel.get_exchange(f"relay.notifications.v1.{application}", ensure=False)
        message = aio_pika.Message(
            body=body,
            content_type="application/json",
            delivery_mode=aio_pika.DeliveryMode.PERSISTENT,
        )
        await exchange.publish(message, routing_key="publish", mandatory=True, timeout=15)
    print("RabbitMQ confirmed publication")


if __name__ == "__main__":
    asyncio.run(main())
