export interface IceServer {
  urls: string[];
  username?: string;
  credential?: string;
}

const DUREE_S = 2 * 60 * 60;
const SANS_RELAIS: IceServer[] = [{ urls: ["stun:stun.cloudflare.com:3478"] }];

/** Identifiants temporaires du relais. Sans relais disponible, seule la liaison directe est proposée. */
export async function identifiantsRelais(
  env: Pick<Env, "TURN_KEY_ID" | "TURN_KEY_API_TOKEN">,
  chercher: typeof fetch = fetch,
): Promise<IceServer[]> {
  if (!env.TURN_KEY_ID || !env.TURN_KEY_API_TOKEN) return SANS_RELAIS;
  try {
    const reponse = await chercher(
      `https://rtc.live.cloudflare.com/v1/turn/keys/${env.TURN_KEY_ID}/credentials/generate-ice-servers`,
      {
        method: "POST",
        headers: { Authorization: `Bearer ${env.TURN_KEY_API_TOKEN}`, "Content-Type": "application/json" },
        body: JSON.stringify({ ttl: DUREE_S }),
        signal: AbortSignal.timeout(5000),
      },
    );
    if (!reponse.ok) throw new Error(`réponse ${reponse.status}`);
    const { iceServers } = await reponse.json<{ iceServers?: IceServer[] }>();
    if (!Array.isArray(iceServers)) throw new Error("réponse inattendue");
    return iceServers;
  } catch (e) {
    console.error("Relais indisponible :", e instanceof Error ? e.message : e);
    return SANS_RELAIS;
  }
}
