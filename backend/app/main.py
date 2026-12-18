from __future__ import annotations

import time
from collections import defaultdict
from contextlib import asynccontextmanager
from typing import Dict, List

from fastapi import FastAPI, HTTPException, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles

from .api.routes import UPLOAD_DIR, router as api_router
from .database.session import Base, SessionLocal, engine
from .services.parking_service import ensure_seed_data

RATE_LIMIT_WINDOW_S = 30
RATE_LIMIT_MAX_REQ = 240
rate_buckets: Dict[str, List[float]] = defaultdict(list)


@asynccontextmanager
async def lifespan(_: FastAPI):
    Base.metadata.create_all(bind=engine)
    with SessionLocal() as db:
        ensure_seed_data(db, reset=False)
    yield


app = FastAPI(
    title="PARKAR AI — Smart Parking Discovery, Routes & Hybrid AI API",
    description="SQLAlchemy + PostGIS-compatible parking discovery, Google Routes proxy, Gemini Vision/Sign analysis, occupancy prediction, JWT RBAC, and municipal analytics.",
    version="3.0.0",
    lifespan=lifespan,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.middleware("http")
async def rate_limit_middleware(request: Request, call_next):
    ip = request.client.host if request.client else "unknown"
    now = time.time()
    recent = [t for t in rate_buckets[ip] if now - t < RATE_LIMIT_WINDOW_S]
    if len(recent) >= RATE_LIMIT_MAX_REQ:
        raise HTTPException(status_code=429, detail="Rate limit exceeded")
    recent.append(now)
    rate_buckets[ip] = recent
    response = await call_next(request)
    response.headers["X-Parkar-Version"] = "3.0.0"
    return response


app.mount("/uploads", StaticFiles(directory=str(UPLOAD_DIR)), name="uploads")
app.include_router(api_router)
