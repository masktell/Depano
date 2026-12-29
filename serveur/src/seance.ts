import { DurableObject } from "cloudflare:workers";
import { identifiantsRelais } from "./relais";

const DUREE_CODE_S = 5 * 60;
const DUREE_SEANCE_MS = 12 * 60 * 60 * 1000;
const ARRIVEES_MAXIMUM = 10;
const TAILLE_MAXIMUM = 16 * 1024;
// Laisse le temps de revenir après une coupure : les appareils essaient pendant 60 secondes.
const ABSENCE_MAXIMUM_MS = 90_000;
// Le téléphone envoie « ping » toutes les 10 secondes.
const SILENCE_MAXIMUM_MS = 30_000;

// Paquets regroupés par les appareils quand ils ne peuvent pas se joindre directement.
const PAQUETS_MAXIMUM = 64 * 1024;

const AUTRE_PARTI = 4003;
const EXPIRE = 4004;
const REFUSE = 4005;

type Role = "pc" | "aidant";
interface Etat { arrivees: number; verifiee?: Verifiee }
/** `billets` contient des empreintes : un billet permet de revenir dans la salle. */
interface Verifiee { limite: number; retours: number; billets: Record<Role, string>; jetons?: Record<Role, string> }
/** `secours` désigne le destinataire des paquets d'une liaison de secours. */
interface Suivi { entree: number; parti: boolean; secours?: Role }

/** Un code : relie un PC et un téléphone, et transmet leurs messages sans les interpréter. */
export class Seance extends DurableObject<Env> {
  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    // Réponse donnée sans réveiller l'objet : les signes de vie ne consomment pas de durée.
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  /** Renvoie false si le code est déjà utilisé. */
  async reserver(): Promise<boolean> {
    if (await this.lireEtat()) return false;
    await this.ctx.storage.put<Etat>("etat", { arrivees: 0 });
    await this.ctx.storage.setAlarm(Date.now() + DUREE_CODE_S * 1000);
    return true;
  }

  async fetch(request: Request): Promise<Response> {
    const chemin = new URL(request.url).pathname.split("/");
    const billet = request.headers.get("Depano-Billet");
    if (chemin[1] === "secours") return this.secourir(chemin[2] as Role, billet ?? "");
    const [, role, code] = chemin;
    if (billet !== null) return this.revenir(role as Role, billet);
    return role === "pc" ? this.entrerPc(code!) : this.entrerAidant();
  }

  async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
    if (this.suivi(ws).parti) return;
    const destinataire = this.suivi(ws).secours;
    if (destinataire) {
      if (typeof message === "string" || message.byteLength > PAQUETS_MAXIMUM) ws.close(REFUSE, "Message refusé");
      else for (const autre of this.secours(destinataire)) autre.send(message);
      return;
    }
    const role = this.role(ws);
    const m = lire(message);
    if (m?.t === "pair" && typeof m.m === "object" && m.m !== null) {
      const transmis = JSON.stringify({ t: "pair", m: m.m });
      // La réécriture peut allonger les nombres : « 1e20 » devient « 100000000000000000000 ».
      if (tropLong(transmis)) await this.refuser(ws);
      else this.transmettre(role === "pc" ? "aidant" : "pc", transmis);
      return;
    }

    const etat = await this.lireEtat();
    if (!etat) return;
    if (m?.t === "verifie" && role === "pc" && !etat.verifiee && this.present("aidant")) {
      await this.consommer(etat);
    } else if (m?.t === "relais" && etat.verifiee) {
      await this.envoyerRelais();
    } else if (m?.t === "fin" && etat.verifiee) {
      await this.terminer(AUTRE_PARTI, "Séance terminée");
    } else {
      await this.refuser(ws);
    }
  }

  /** Le code ne sert plus : seuls les deux appareils vérifiés peuvent revenir, avec leur billet. */
  private async consommer(etat: Etat): Promise<void> {
    const billets = { pc: tirerBillet(), aidant: tirerBillet() };
    const limite = Date.now() + DUREE_SEANCE_MS;
    await this.ctx.storage.put<Etat>("etat", {
      ...etat,
      verifiee: { limite, retours: 0, billets: { pc: await empreinte(billets.pc), aidant: await empreinte(billets.aidant) } },
    });
    await this.ctx.storage.setAlarm(limite);
    await this.envoyerRelais();
    this.envoyer("pc", { t: "billet", b: billets.pc });
    this.envoyer("aidant", { t: "billet", b: billets.aidant });
  }

  /**
   * Transporte les paquets de deux appareils qui ne se joignent pas directement, par exemple à travers un VPN.
   * Ils restent chiffrés entre les deux appareils.
   */
  private async secourir(role: Role, jeton: string): Promise<Response> {
    const recue = await empreinte(jeton);
    const etat = await this.lireEtat();
    if (etat?.verifiee?.jetons?.[role] !== recue) return new Response(null, { status: 404 });
    for (const ws of this.secours(role)) ws.close(AUTRE_PARTI, "Remplacé");
    const { 0: client, 1: serveur } = new WebSocketPair();
    this.ctx.acceptWebSocket(serveur, [`secours-${role}`]);
    serveur.serializeAttachment({ entree: Date.now(), parti: false, secours: role === "pc" ? "aidant" : "pc" } satisfies Suivi);
    return new Response(null, { status: 101, webSocket: client });
  }

  private async revenir(role: Role, billet: string): Promise<Response> {
    const recue = await empreinte(billet);
    const etat = await this.lireEtat();
    if (etat?.verifiee?.billets[role] !== recue) return new Response(null, { status: 404 });
    // L'ancienne connexion peut paraître ouverte longtemps après une coupure.
    for (const ws of this.ouverts(role)) {
      this.marquerParti(ws);
      ws.close(AUTRE_PARTI, "Remplacé");
    }
    const complet = this.present(role === "pc" ? "aidant" : "pc");
    const n = etat.verifiee.retours + 1;
    if (complet) {
      await this.ctx.storage.put<Etat>("etat", { ...etat, verifiee: { ...etat.verifiee, retours: n } });
      await this.ctx.storage.setAlarm(etat.verifiee.limite);
    }
    return this.accepter(role, () => {
      if (!complet) return;
      this.envoyer("pc", { t: "retour", n });
      this.envoyer("aidant", { t: "retour", n });
    });
  }

  private async refuser(ws: WebSocket): Promise<void> {
    ws.close(REFUSE, "Message refusé");
    await this.partir(ws);
  }

  async webSocketClose(ws: WebSocket): Promise<void> {
    await this.partir(ws);
  }

  async webSocketError(ws: WebSocket): Promise<void> {
    await this.partir(ws);
  }

  async alarm(): Promise<void> {
    const limite = (await this.lireEtat())?.verifiee?.limite;
    if (limite && Date.now() < limite) await this.terminer(AUTRE_PARTI, "Séance abandonnée");
    else await this.terminer(EXPIRE, "Code expiré");
  }

  private async entrerPc(code: string): Promise<Response> {
    if (!(await this.lireEtat()) || this.present("pc")) return new Response(null, { status: 409 });
    return this.accepter("pc", (ws) => ws.send(JSON.stringify({ t: "code", code, duree: DUREE_CODE_S })));
  }

  private async entrerAidant(): Promise<Response> {
    const etat = await this.lireEtat();
    if (!etat || etat.verifiee || !this.present("pc")) return new Response(null, { status: 404 });
    await this.libererPlace();
    if (this.present("aidant")) return new Response(null, { status: 409 });
    if (etat.arrivees >= ARRIVEES_MAXIMUM) return new Response(null, { status: 404 });
    await this.ctx.storage.put<Etat>("etat", { ...etat, arrivees: etat.arrivees + 1 });
    return this.accepter("aidant", () => this.envoyer("pc", { t: "arrivee" }));
  }

  /** Écarte un téléphone déjà parti ou muet : après une coupure, l'aidant peut revenir avec le même code. */
  private async libererPlace(): Promise<void> {
    for (const ws of this.ctx.getWebSockets("aidant")) {
      const signe = this.ctx.getWebSocketAutoResponseTimestamp(ws)?.getTime() ?? 0;
      const muet = Date.now() - Math.max(signe, this.suivi(ws).entree) > SILENCE_MAXIMUM_MS;
      if (ws.readyState === WebSocket.OPEN && !muet) continue;
      if (ws.readyState === WebSocket.OPEN) ws.close(AUTRE_PARTI, "Remplacé");
      await this.partir(ws);
    }
  }

  private accepter(role: Role, ensuite: (ws: WebSocket) => void): Response {
    const { 0: client, 1: serveur } = new WebSocketPair();
    this.ctx.acceptWebSocket(serveur, [role]);
    serveur.serializeAttachment({ entree: Date.now(), parti: false } satisfies Suivi);
    ensuite(serveur);
    return new Response(null, { status: 101, webSocket: client });
  }

  /** Signale un départ une seule fois. Avant la vérification, le départ du PC termine tout. */
  private async partir(ws: WebSocket): Promise<void> {
    if (this.suivi(ws).parti || this.suivi(ws).secours) return;
    this.marquerParti(ws);
    const role = this.role(ws);
    const limite = (await this.lireEtat())?.verifiee?.limite;
    if (limite) {
      this.envoyer(role === "pc" ? "aidant" : "pc", { t: "depart" });
      await this.ctx.storage.setAlarm(Math.min(limite, Date.now() + ABSENCE_MAXIMUM_MS));
    } else if (role === "pc") await this.terminer(AUTRE_PARTI, "PC déconnecté");
    else this.envoyer("pc", { t: "depart" });
  }

  private async terminer(motif: number, texte: string): Promise<void> {
    for (const ws of this.ctx.getWebSockets()) {
      this.marquerParti(ws);
      if (ws.readyState === WebSocket.OPEN) ws.close(motif, texte);
    }
    await this.ctx.storage.deleteAlarm();
    await this.ctx.storage.deleteAll();
  }

  private async envoyerRelais(): Promise<void> {
    const iceServers = await identifiantsRelais(this.env);
    const jetons = { pc: tirerBillet(), aidant: tirerBillet() };
    const empreintes = { pc: await empreinte(jetons.pc), aidant: await empreinte(jetons.aidant) };
    const etat = await this.lireEtat();
    if (!etat?.verifiee) return;
    await this.ctx.storage.put<Etat>("etat", { ...etat, verifiee: { ...etat.verifiee, jetons: empreintes } });
    this.envoyer("pc", { t: "relais", iceServers, secours: jetons.pc });
    this.envoyer("aidant", { t: "relais", iceServers, secours: jetons.aidant });
  }

  private envoyer(role: Role, message: unknown): void {
    this.transmettre(role, JSON.stringify(message));
  }

  private transmettre(role: Role, message: string): void {
    for (const ws of this.ouverts(role)) ws.send(message);
  }

  private present = (role: Role) => this.ouverts(role).length > 0;
  private ouverts = (role: Role) =>
    this.ctx.getWebSockets(role).filter((ws) => ws.readyState === WebSocket.OPEN && !this.suivi(ws).parti);
  private secours = (role: Role) =>
    this.ctx.getWebSockets(`secours-${role}`).filter((ws) => ws.readyState === WebSocket.OPEN);
  private suivi = (ws: WebSocket) => ws.deserializeAttachment() as Suivi;
  private marquerParti = (ws: WebSocket) => ws.serializeAttachment({ ...this.suivi(ws), parti: true });
  private role = (ws: WebSocket) => this.ctx.getTags(ws)[0] as Role;
  private lireEtat = () => this.ctx.storage.get<Etat>("etat");
}

const hexa = (octets: Uint8Array) => [...octets].map((o) => o.toString(16).padStart(2, "0")).join("");
const tirerBillet = () => hexa(crypto.getRandomValues(new Uint8Array(32)));
const empreinte = async (texte: string) =>
  hexa(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(texte))));

const tropLong = (message: string) => new TextEncoder().encode(message).length > TAILLE_MAXIMUM;

function lire(message: string | ArrayBuffer): { t?: unknown; m?: unknown } | null {
  if (typeof message !== "string" || tropLong(message)) return null;
  try {
    return JSON.parse(message);
  } catch {
    return null;
  }
}
