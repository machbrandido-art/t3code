// @effect-diagnostics nodeBuiltinImport:off
import * as NodeFSP from "node:fs/promises";
import * as NodeOS from "node:os";
import * as NodePath from "node:path";

import { AuthProvidersManageScope } from "@t3tools/contracts";
import * as Effect from "effect/Effect";
import * as Schema from "effect/Schema";
import {
  HttpRouter,
  HttpServerRequest,
  HttpServerRespondable,
  HttpServerResponse,
} from "effect/http";

import * as EnvironmentAuth from "./auth/EnvironmentAuth.ts";
import {
  failEnvironmentAuthInvalid,
  failEnvironmentInternal,
  failEnvironmentScopeRequired,
} from "./auth/http.ts";

interface ProviderInput {
  readonly id: string;
  readonly baseUrl: string;
  readonly apiKey: string;
  readonly models: ReadonlyArray<string>;
}

class PiProviderError extends Schema.TaggedError<PiProviderError>()("PiProviderError", {
  cause: Schema.Defect(),
}) {}

function parseInput(value: unknown): ProviderInput | null {
  const input = value as Partial<ProviderInput> | null;
  if (!input || typeof input.id !== "string" || !/^[A-Za-z0-9_.-]{1,64}$/.test(input.id)) {
    return null;
  }
  if (typeof input.baseUrl !== "string" || !/^https?:\/\//.test(input.baseUrl)) return null;
  // Pi runs keys starting with "!" as shell commands.
  if (typeof input.apiKey !== "string" || !input.apiKey || input.apiKey.startsWith("!")) {
    return null;
  }
  if (!Array.isArray(input.models) || input.models.length === 0) return null;
  if (!input.models.every((model) => typeof model === "string" && model.length > 0)) return null;
  return input as ProviderInput;
}

/** Merges one OpenAI-compatible provider into Pi's models.json, keeping a .bak copy. */
async function saveProvider(input: ProviderInput): Promise<void> {
  const dir = process.env.PI_CODING_AGENT_DIR ?? NodePath.join(NodeOS.homedir(), ".pi", "agent");
  const file = NodePath.join(dir, "models.json");
  await NodeFSP.mkdir(dir, { recursive: true });

  const old = await NodeFSP.readFile(file, "utf8").catch((error: NodeJS.ErrnoException) => {
    if (error.code === "ENOENT") return null;
    throw error;
  });
  // A file that does not parse is left alone rather than overwritten.
  const config = old === null ? {} : JSON.parse(old);
  if (old !== null) await NodeFSP.writeFile(`${file}.bak`, old, { mode: 0o600 });

  const providers = (config.providers ??= {});
  const provider = Object.hasOwn(providers, input.id) ? providers[input.id] : {};
  const models: Array<{ id: string }> = provider.models ?? [];
  for (const id of input.models) {
    if (!models.some((model) => model.id === id)) models.push({ id });
  }
  providers[input.id] = {
    ...provider,
    baseUrl: input.baseUrl,
    api: "openai-completions",
    apiKey: input.apiKey,
    models,
  };

  await NodeFSP.writeFile(`${file}.tmp`, `${JSON.stringify(config, null, 2)}\n`, { mode: 0o600 });
  await NodeFSP.rename(`${file}.tmp`, file);
}

export const layerPiProvidersRoute = HttpRouter.add(
  "POST",
  "/api/pi/providers",
  Effect.gen(function* () {
    const request = yield* HttpServerRequest.HttpServerRequest;
    const serverAuth = yield* EnvironmentAuth.EnvironmentAuth;
    const session = yield* serverAuth.authenticateHttpRequest(request).pipe(
      Effect.catchIf(EnvironmentAuth.isServerAuthCredentialError, (error) =>
        failEnvironmentAuthInvalid(
          EnvironmentAuth.serverAuthCredentialReason(error),
          EnvironmentAuth.serverAuthDpopFailureReason(error),
          EnvironmentAuth.serverAuthCredentialFailureReason(error),
        ),
      ),
      Effect.catchIf(EnvironmentAuth.isServerAuthInternalError, (error) =>
        failEnvironmentInternal("internal_error", error),
      ),
    );
    if (!session.scopes.includes(AuthProvidersManageScope)) {
      return yield* failEnvironmentScopeRequired(AuthProvidersManageScope);
    }
    // Requiring JSON forces a CORS preflight, so other sites cannot post with our cookie.
    if (!request.headers["content-type"]?.startsWith("application/json")) {
      return HttpServerResponse.text("Expected JSON.", { status: 415 });
    }
    const input = parseInput(yield* request.json);
    if (input === null) {
      return HttpServerResponse.text("Check the name, base URL, key and models.", { status: 400 });
    }
    yield* Effect.tryPromise({
      try: () => saveProvider(input),
      catch: (cause) => new PiProviderError({ cause }),
    });
    return HttpServerResponse.empty({ status: 204 });
  }).pipe(
    Effect.catchTags({
      EnvironmentAuthInvalidError: HttpServerRespondable.toResponse,
      EnvironmentInternalError: HttpServerRespondable.toResponse,
      EnvironmentScopeRequiredError: HttpServerRespondable.toResponse,
      PiProviderError: () =>
        Effect.succeed(
          HttpServerResponse.text("models.json could not be read or written.", { status: 500 }),
        ),
    }),
  ),
);
