from fastapi import FastAPI

app = FastAPI(
    title="FIXER API",
    description="Backend foundation for the FIXER messaging app.",
    version="0.1.0",
)


@app.get("/health", tags=["health"])
async def health() -> dict[str, str]:
    """Basic process health only; this does not claim database readiness."""
    return {
        "status": "ok",
        "service": "fixer-api",
        "stage": "foundation",
    }
