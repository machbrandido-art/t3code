import type { EnvironmentId } from "@t3tools/contracts";
import { useState } from "react";

import { resolvePrimaryEnvironmentHttpUrl } from "../../environments/primary/target";
import { usePrimaryEnvironmentId } from "../../state/environments";
import { Button } from "../ui/button";
import { Input } from "../ui/input";
import { WizardPopup, WizardHeader, WizardFooter, WizardPanel } from "../ui/wizard";
import { Dialog } from "../ui/dialog";

const PRESETS = [
  { title: "Custom provider", id: "", baseUrl: "", model: "model-id" },
  {
    title: "NVIDIA NIM",
    id: "nvidia",
    baseUrl: "https://integrate.api.nvidia.com/v1",
    model: "nvidia/nemotron-3-ultra-550b-a55b",
  },
  {
    title: "OpenRouter",
    id: "openrouter",
    baseUrl: "https://openrouter.ai/api/v1",
    model: "vendor/model-id",
  },
] as const;

type Preset = (typeof PRESETS)[number];

export function PiApiProviders({ environmentId }: { readonly environmentId: EnvironmentId }) {
  const primaryEnvironmentId = usePrimaryEnvironmentId();
  const [preset, setPreset] = useState<Preset | null>(null);
  const [id, setId] = useState("");
  const [baseUrl, setBaseUrl] = useState("");
  const [apiKey, setApiKey] = useState("");
  const [models, setModels] = useState("");
  const [status, setStatus] = useState("");

  // The server writes its own file, so only offer this for the server serving this page.
  if (environmentId !== primaryEnvironmentId) return null;

  const open = (next: Preset) => {
    setPreset(next);
    setId(next.id);
    setBaseUrl(next.baseUrl);
    setApiKey("");
    setModels("");
    setStatus("");
  };

  const save = async () => {
    const list = models.split(/[\s,]+/).filter(Boolean);
    if (!id.trim() || !baseUrl.trim() || !apiKey.trim() || list.length === 0) {
      setStatus("Fill in every field.");
      return;
    }
    setStatus("Saving...");
    try {
      const response = await fetch(resolvePrimaryEnvironmentHttpUrl("/api/pi/providers"), {
        method: "POST",
        credentials: "include",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          id: id.trim(),
          baseUrl: baseUrl.trim(),
          apiKey: apiKey.trim(),
          models: list,
        }),
      });
      setStatus(
        response.ok
          ? "Saved. Refresh providers to see the models."
          : `Could not save (${response.status}): ${await response.text()}`,
      );
    } catch (error) {
      setStatus(`Could not save: ${String(error)}`);
    }
  };

  const fields = [
    { label: "Name", value: id, set: setId, hint: "my-provider", type: "text" },
    { label: "Base URL", value: baseUrl, set: setBaseUrl, hint: "https://host/v1", type: "url" },
    { label: "API key", value: apiKey, set: setApiKey, hint: "sk-...", type: "password" },
    {
      label: "Model IDs (comma separated)",
      value: models,
      set: setModels,
      hint: preset?.model ?? "",
      type: "text",
    },
  ];

  return (
    <div className="grid gap-2 pt-2">
      <div className="text-sm font-medium text-foreground">Pi API providers</div>
      {PRESETS.map((item) => (
        <Button key={item.title} variant="outline" onClick={() => open(item)}>
          {item.title}
        </Button>
      ))}
      <Dialog open={preset !== null} onOpenChange={(next) => !next && setPreset(null)}>
        <WizardPopup>
          <WizardHeader title={preset?.title ?? ""} description="Saved to Pi's models.json on the server." />
          <WizardPanel>
            <div className="grid gap-3">
              {fields.map((field) => (
                <label key={field.label} className="grid gap-1 text-sm text-foreground">
                  {field.label}
                  <Input
                    type={field.type}
                    value={field.value}
                    placeholder={field.hint}
                    autoCapitalize="none"
                    autoCorrect="off"
                    onChange={(event) => field.set(event.target.value)}
                  />
                </label>
              ))}
              {status ? <p className="text-sm text-muted-foreground">{status}</p> : null}
            </div>
          </WizardPanel>
          <WizardFooter>
            <Button variant="outline" size="sm" onClick={() => setPreset(null)}>
              Close
            </Button>
            <Button size="sm" onClick={() => void save()}>
              Save
            </Button>
          </WizardFooter>
        </WizardPopup>
      </Dialog>
    </div>
  );
}
