"""Graba el saludo hablado.

    tools/venv/bin/python -I tools/saludo.py "Hola" salida.mp3

Un tercer dato opcional cambia la voz (es-CO-GonzaloNeural).
Necesita edge-tts (tools/venv/bin/pip install edge-tts) y envia el texto a un servicio de voz de Microsoft.
"""
import asyncio
import sys


async def main(text, out, voice="es-CO-GonzaloNeural"):
    import edge_tts

    for attempt in range(1, 5):
        try:
            await edge_tts.Communicate(text, voice, connect_timeout=15, receive_timeout=20).save(out)
            return 0
        except Exception as e:
            print(f"intento {attempt}: {type(e).__name__}: {e}", file=sys.stderr)
            await asyncio.sleep(1.5)
    return 1


if __name__ == "__main__":
    if any(a in ("-h", "--help") for a in sys.argv[1:]):
        print(__doc__.strip())
        sys.exit(0)
    if len(sys.argv) not in (3, 4):
        sys.exit(__doc__)
    sys.exit(asyncio.run(main(*sys.argv[1:])))
