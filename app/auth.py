"""Supabase user access-token verification.

Verifies `Authorization: Bearer <access_token>` issued by Supabase Auth:
- Asymmetric signing keys (ES256/RS256): public keys from the project JWKS
  (`<SUPABASE_URL>/auth/v1/.well-known/jwks.json`), cached in memory.
- Legacy shared secret (HS256): `ZEV_SUPABASE_JWT_SECRET`, if configured.

Checks: signature, `exp`, `iss == <SUPABASE_URL>/auth/v1`, `aud` (default
"authenticated"), non-empty `sub`. The token is never logged; only a short
hash of `sub` is exposed for rate limiting/log correlation.
"""

from __future__ import annotations

import hashlib
import logging
from dataclasses import dataclass

from . import errors, plans
from .errors import ApiError

log = logging.getLogger("zev.auth")

ASYMMETRIC_ALGS = ["ES256", "RS256", "EdDSA"]


@dataclass(frozen=True)
class Principal:
    subject_hash: str  # sha256(sub)[:16]; never the raw id in logs
    plan: str = "free"
    until: int | None = None  # unix seconds, when a paid plan ends


class NoAuth:
    """Development only (enforced in config.py)."""

    enabled = False

    def verify(self, authorization: str | None) -> Principal | None:
        return None


class SupabaseAuth:
    enabled = True

    def __init__(self, supabase_url: str | None, jwt_secret: str | None, audience: str,
                 leeway_seconds: float = 30.0, allow_anonymous: bool = False) -> None:
        import jwt  # PyJWT[crypto]

        self._jwt = jwt
        self._secret = jwt_secret
        self._audience = audience
        self._leeway = leeway_seconds
        self._allow_anonymous = allow_anonymous
        self._issuer = supabase_url.rstrip("/") + "/auth/v1" if supabase_url else None
        self._jwks = (
            jwt.PyJWKClient(self._issuer + "/.well-known/jwks.json", cache_keys=True,
                            lifespan=600, timeout=5)
            if self._issuer else None
        )

    def _claims(self, authorization: str | None) -> dict:
        jwt = self._jwt
        if not authorization or not authorization.lower().startswith("bearer "):
            raise ApiError(401, errors.UNAUTHORIZED, "Missing bearer token",
                           {"WWW-Authenticate": "Bearer"})
        token = authorization[7:].strip()
        if not token or len(token) > 8192:
            raise ApiError(401, errors.UNAUTHORIZED, "Invalid bearer token",
                           {"WWW-Authenticate": "Bearer"})
        try:
            header = jwt.get_unverified_header(token)
            alg = header.get("alg")
            if alg == "HS256":
                if not self._secret:
                    raise jwt.InvalidAlgorithmError("HS256 not configured")
                key, algorithms = self._secret, ["HS256"]
            elif alg in ASYMMETRIC_ALGS:
                if self._jwks is None:
                    raise jwt.InvalidAlgorithmError("JWKS not configured")
                key, algorithms = self._jwks.get_signing_key_from_jwt(token), [alg]
            else:
                raise jwt.InvalidAlgorithmError("unsupported alg")
            options = {"require": ["exp", "sub", "aud"]}
            kwargs = {"audience": self._audience, "leeway": self._leeway}
            if self._issuer:
                options["require"].append("iss")
                kwargs["issuer"] = self._issuer
            claims = jwt.decode(token, key, algorithms=algorithms, options=options, **kwargs)
        except jwt.ExpiredSignatureError:
            raise ApiError(401, errors.UNAUTHORIZED, "Token expired",
                           {"WWW-Authenticate": 'Bearer error="invalid_token"'}) from None
        except jwt.PyJWKClientConnectionError:
            log.error("jwks_unavailable")
            raise ApiError(503, errors.BUSY, "Auth keys unavailable", {"Retry-After": "3"}) from None
        except (jwt.PyJWTError, ValueError, KeyError) as exc:
            log.info("auth_rejected reason=%s", type(exc).__name__)
            raise ApiError(401, errors.UNAUTHORIZED, "Invalid bearer token",
                           {"WWW-Authenticate": 'Bearer error="invalid_token"'}) from None

        sub = claims.get("sub")
        if not isinstance(sub, str) or not sub:
            raise ApiError(401, errors.UNAUTHORIZED, "Invalid bearer token",
                           {"WWW-Authenticate": 'Bearer error="invalid_token"'})
        return claims

    @staticmethod
    def _hash(claims: dict) -> str:
        return hashlib.sha256(claims["sub"].encode()).hexdigest()[:16]

    def verify(self, authorization: str | None) -> Principal:
        claims = self._claims(authorization)
        self._admit(claims)
        plan = plans.of(claims)
        return Principal(subject_hash=self._hash(claims), plan=plan, until=claims["until"] if plan != "free" else None)

    def _admit(self, claims: dict) -> None:
        # Only signed-in end users. anon / service_role / missing role are refused.
        if claims.get("role") != "authenticated":
            raise ApiError(403, errors.FORBIDDEN, "Token role not allowed")
        # Supabase anonymous sign-ins are role=authenticated with is_anonymous=true.
        # Closed beta: refused unless ZEV_ALLOW_ANONYMOUS_USERS=true. Any non-boolean value is refused.
        anonymous = claims.get("is_anonymous", False)
        if anonymous is not False and not (anonymous is True and self._allow_anonymous):
            raise ApiError(403, errors.FORBIDDEN, "Anonymous users are not allowed")


class FirebaseAuth(SupabaseAuth):
    """Firebase ID tokens. Same checks with Google's public keys: iss and aud name our project.

    Anyone can make an account with an invented address, so an unconfirmed email is refused.
    """

    JWKS = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"

    def __init__(self, project_id: str) -> None:
        super().__init__(None, None, project_id)
        self._issuer = "https://securetoken.google.com/" + project_id
        self._jwks = self._jwt.PyJWKClient(self.JWKS, cache_keys=True, lifespan=600, timeout=5)

    def _admit(self, claims: dict) -> None:
        firebase = claims.get("firebase")
        provider = firebase.get("sign_in_provider") if isinstance(firebase, dict) else None
        if provider in (None, "anonymous", "custom") or claims.get("email_verified") is not True:
            raise ApiError(403, errors.FORBIDDEN, "A confirmed email is required")

    def buyer(self, authorization: str | None) -> tuple[str, str | None]:
        """Who is paying: (user id, address for the receipt). For app/pay.py only; neither is ever logged."""
        claims = self._claims(authorization)
        self._admit(claims)
        return claims["sub"], claims.get("email")

    def admin(self, authorization: str | None) -> tuple[str, str]:
        """One of the founders: (short hash of the user, address). `admin` is a claim only the project's owner can set."""
        claims = self._claims(authorization)
        self._admit(claims)
        if claims.get("admin") is not True or not isinstance(claims.get("email"), str):
            raise ApiError(403, errors.FORBIDDEN, "Only for an admin")
        return self._hash(claims), claims["email"]

    def unconfirmed(self, authorization: str | None) -> tuple[str, str]:
        """Whose address waits to be confirmed: (short hash of the user, address). Good for nothing but sending that email."""
        claims = self._claims(authorization)
        firebase, email = claims.get("firebase"), claims.get("email")
        provider = firebase.get("sign_in_provider") if isinstance(firebase, dict) else None
        if provider != "password" or not isinstance(email, str) or "@" not in email or any(c in email for c in "\r\n,;<>") or claims.get("email_verified") is True:
            raise ApiError(403, errors.FORBIDDEN, "Nothing to confirm")
        return self._hash(claims), email
