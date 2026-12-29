import { exports } from "cloudflare:workers";

let numero = 0;
/** Adresse IP nouvelle à chaque appel : la limite par adresse ne gêne pas les autres tests. */
export const nouvelleIp = () => `2001:db8:0:${(++numero).toString(16)}::1`;

export const demander = (chemin: string, entetes: Record<string, string> = {}, ip = nouvelleIp()) =>
  exports.default.fetch(`https://depano.test${chemin}`, {
    headers: { Upgrade: "websocket", "CF-Connecting-IP": ip, ...entetes },
  });

export class Appareil {
  private readonly recus: any[] = [];
  private readonly attentes: ((m: any) => void)[] = [];
  readonly fermeture: Promise<number>;

  constructor(readonly ws: WebSocket) {
    this.fermeture = new Promise((r) => ws.addEventListener("close", (e) => r(e.code)));
    ws.addEventListener("message", (e) => {
      if (e.data === "pong") return;
      const m = JSON.parse(e.data as string);
      const attente = this.attentes.shift();
      if (attente) attente(m);
      else this.recus.push(m);
    });
    ws.accept();
  }

  envoyer(m: unknown) {
    this.ws.send(typeof m === "string" ? m : JSON.stringify(m));
  }

  suivant(): Promise<any> {
    const m = this.recus.shift();
    if (m) return Promise.resolve(m);
    return new Promise((r, rejeter) => {
      const delai = setTimeout(() => rejeter(new Error("Aucun message reçu")), 2000);
      this.attentes.push((v) => { clearTimeout(delai); r(v); });
    });
  }

  /** Vrai si rien n'arrive pendant un court instant. */
  async silencieux(): Promise<boolean> {
    await new Promise((r) => setTimeout(r, 100));
    return this.recus.length === 0;
  }
}

const relier = (r: Response) => {
  if (r.status !== 101 || !r.webSocket) throw new Error(`Liaison refusée : ${r.status}`);
  return new Appareil(r.webSocket);
};

export async function ouvrirPc(): Promise<{ pc: Appareil; code: string; duree: number }> {
  const pc = relier(await demander("/pc"));
  const { t, code, duree } = await pc.suivant();
  if (t !== "code") throw new Error(`Message inattendu : ${t}`);
  return { pc, code, duree };
}

export const ouvrirAidant = async (code: string) => relier(await demander(`/aidant/${code}`));

/** Un PC et un téléphone reliés, l'arrivée étant déjà signalée au PC. */
export async function ouvrirPaire() {
  const { pc, code } = await ouvrirPc();
  const aidant = await ouvrirAidant(code);
  await pc.suivant();
  return { pc, aidant, code };
}

export type Role = "pc" | "aidant";

/** Une paire vérifiée, avec le billet de chaque appareil. */
export async function ouvrirVerifiee() {
  const paire = await ouvrirPaire();
  paire.pc.envoyer({ t: "verifie" });
  const billet = async (appareil: Appareil): Promise<string> => {
    let m;
    do m = await appareil.suivant(); while (m.t !== "billet");
    return m.b;
  };
  return { ...paire, billets: { pc: await billet(paire.pc), aidant: await billet(paire.aidant) } };
}

export const revenir = async (role: Role, code: string, billet: string) =>
  relier(await demander(`/${role}/${code}`, { "Depano-Billet": billet }));

/** Une paire vérifiée, avec le jeton de secours de chaque appareil. */
export async function ouvrirSecourable() {
  const paire = await ouvrirPaire();
  paire.pc.envoyer({ t: "verifie" });
  return { ...paire, jetons: { pc: (await paire.pc.suivant()).secours, aidant: (await paire.aidant.suivant()).secours } as Record<Role, string> };
}

/** Ouvre une liaison de secours et garde les paquets reçus. */
export async function secourir(role: Role, code: string, jeton: string) {
  const reponse = await demander(`/secours/${role}/${code}`, { "Depano-Billet": jeton });
  if (!reponse.webSocket) throw new Error(`Liaison refusée : ${reponse.status}`);
  const ws = reponse.webSocket;
  const paquets: number[][] = [];
  ws.binaryType = "arraybuffer";
  ws.addEventListener("message", (e) => paquets.push([...new Uint8Array(e.data as ArrayBuffer)]));
  const fermeture = new Promise<number>((r) => ws.addEventListener("close", (e) => r(e.code)));
  ws.accept();
  return { ws, paquets, fermeture };
}
