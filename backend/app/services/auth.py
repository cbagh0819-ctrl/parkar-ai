from __future__ import annotations

import hashlib
import hmac
import os
import secrets
from datetime import datetime, timedelta, timezone
from typing import Optional

import jwt
from fastapi import Depends, Header, HTTPException
from sqlalchemy.orm import Session

from ..database.session import get_db
from ..models.orm import UserORM

# Never hardcode production secrets; ephemeral key used strictly when PARKAR_JWT_SECRET env is unset
_EPHEMERAL_DEV_SECRET = secrets.token_urlsafe(32)
JWT_ALGORITHM = "HS256"
TOKEN_EXPIRE_HOURS = 48


def _jwt_secret() -> str:
    return os.getenv("PARKAR_JWT_SECRET") or _EPHEMERAL_DEV_SECRET


def hash_password(password: str) -> str:
    salt = secrets.token_hex(16)
    dk = hashlib.scrypt(password.encode("utf-8"), salt=salt.encode("utf-8"), n=16384, r=8, p=1)
    return f"scrypt${salt}${dk.hex()}"


def verify_password(password: str, stored_hash: str) -> bool:
    try:
        scheme, salt, expected_hex = stored_hash.split("$", 2)
        if scheme != "scrypt":
            return False
        dk = hashlib.scrypt(password.encode("utf-8"), salt=salt.encode("utf-8"), n=16384, r=8, p=1)
        return hmac.compare_digest(dk.hex(), expected_hex)
    except Exception:
        return False


def create_access_token(user: UserORM) -> str:
    now = datetime.now(timezone.utc)
    payload = {
        "sub": user.id,
        "email": user.email,
        "role": user.role,
        "iat": int(now.timestamp()),
        "exp": int((now + timedelta(hours=TOKEN_EXPIRE_HOURS)).timestamp()),
    }
    return jwt.encode(payload, _jwt_secret(), algorithm=JWT_ALGORITHM)


def decode_token(token: str) -> dict:
    try:
        return jwt.decode(token, _jwt_secret(), algorithms=[JWT_ALGORITHM])
    except jwt.PyJWTError as exc:
        raise HTTPException(status_code=401, detail=f"Invalid or expired token: {exc}")


def get_current_user(
    authorization: Optional[str] = Header(default=None),
    db: Session = Depends(get_db),
) -> UserORM:
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=401, detail="Authentication required (Bearer JWT token)")
    token = authorization.split(" ", 1)[1].strip()
    payload = decode_token(token)
    user = db.get(UserORM, payload.get("sub"))
    if not user:
        raise HTTPException(status_code=401, detail="Authenticated user not found")
    return user


def get_optional_user(
    authorization: Optional[str] = Header(default=None),
    db: Session = Depends(get_db),
) -> Optional[UserORM]:
    if not authorization or not authorization.lower().startswith("bearer "):
        return None
    token = authorization.split(" ", 1)[1].strip()
    try:
        payload = decode_token(token)
        return db.get(UserORM, payload.get("sub"))
    except HTTPException:
        return None


def require_admin(user: UserORM = Depends(get_current_user)) -> UserORM:
    if user.role != "ADMIN":
        raise HTTPException(status_code=403, detail="Municipal ADMIN role required")
    return user


def require_shopkeeper_or_admin(user: UserORM = Depends(get_current_user)) -> UserORM:
    if user.role not in ("SHOPKEEPER", "ADMIN"):
        raise HTTPException(status_code=403, detail="SHOPKEEPER or ADMIN role required")
    return user
