export { Seance } from "./seance";

const TIRAGES_MAXIMUM = 10;
const refus = (status: number) => new Response(null, { status });

export default {
  async fetch(request, env): Promise<Response> {
    const { pathname } = new URL(request.url);
    const [, secours, role, code] = /^\/(secours\/)?(pc|aidant)\/(\d{6})$/.exec(pathname) ?? [];
    if (pathname !== "/pc" && !code) return refus(404);
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") return refus(426);

    const ip = request.headers.get("CF-Connecting-IP") ?? "inconnue";
    // Le secours a son propre compte : il ne doit pas empêcher un appareil de revenir après une coupure.
    if (!(await env.LIMITE_IP.limit({ key: (secours ?? "") + reseau(ip) })).success) return refus(429);

    // Un PC ne rejoint un code existant qu'avec son billet.
    if (role === "pc" && !request.headers.has("Depano-Billet")) return refus(404);
    if (code) return seance(env, code).fetch(request);
    for (let i = 0; i < TIRAGES_MAXIMUM; i++) {
      const tire = tirerCode();
      if (await seance(env, tire).reserver())
        return seance(env, tire).fetch(new Request(`https://seance/pc/${tire}`, request));
    }
    return refus(503);
  },
} satisfies ExportedHandler<Env>;

const seance = (env: Env, code: string) => env.SEANCES.get(env.SEANCES.idFromName(code));

/** Un abonné IPv6 dispose de tout un réseau /64 : il compte comme une seule adresse. */
function reseau(ip: string): string {
  if (!ip.includes(":") || ip.includes(".")) return ip;
  const [debut = "", fin] = ip.split("::");
  const groupes = debut ? debut.split(":") : [];
  if (fin !== undefined) {
    const suite = fin ? fin.split(":") : [];
    while (groupes.length + suite.length < 8) groupes.push("0");
    groupes.push(...suite);
  }
  return groupes.slice(0, 4).map((g) => parseInt(g, 16).toString(16)).join(":");
}

/** Six chiffres équiprobables : les tirages au-delà du dernier multiple d'un million sont écartés. */
function tirerCode(): string {
  const limite = 4_294_000_000;
  const tirage = new Uint32Array(1);
  do crypto.getRandomValues(tirage); while (tirage[0]! >= limite);
  return String(tirage[0]! % 1_000_000).padStart(6, "0");
}
