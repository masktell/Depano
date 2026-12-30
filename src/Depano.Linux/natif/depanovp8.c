/* Encodeur VP8 de libvpx derrière quatre fonctions, pour ne dépendre d'aucune version installée sur le PC. */
#include <stdlib.h>
#include <string.h>
#include <vpx/vpx_encoder.h>
#include <vpx/vp8cx.h>

#define EXPORT __attribute__((visibility("default")))

typedef struct {
    vpx_codec_ctx_t codec;
    vpx_codec_enc_cfg_t reglage;
    vpx_image_t image;
    vpx_codec_pts_t instant;
    unsigned char *tampon;
    size_t capacite;
} encodeur;

EXPORT void depano_vp8_fermer(encodeur *e) {
    if (!e) return;
    vpx_codec_destroy(&e->codec);
    vpx_img_free(&e->image);
    free(e->tampon);
    free(e);
}

EXPORT encodeur *depano_vp8_ouvrir(int largeur, int hauteur, int kbits, int cadence, int fils) {
    encodeur *e = calloc(1, sizeof *e);
    if (!e) return NULL;
    if (vpx_codec_enc_config_default(vpx_codec_vp8_cx(), &e->reglage, 0)) goto echec;
    e->reglage.g_w = largeur;
    e->reglage.g_h = hauteur;
    e->reglage.g_timebase.num = 1;
    e->reglage.g_timebase.den = cadence;
    e->reglage.g_threads = fils;
    e->reglage.g_lag_in_frames = 0;
    e->reglage.g_error_resilient = VPX_ERROR_RESILIENT_DEFAULT;
    e->reglage.rc_end_usage = VPX_CBR;
    e->reglage.rc_target_bitrate = kbits;
    e->reglage.rc_dropframe_thresh = 0;
    e->reglage.rc_resize_allowed = 0;
    e->reglage.rc_min_quantizer = 4;
    e->reglage.rc_max_quantizer = 56;
    e->reglage.rc_undershoot_pct = 100;
    e->reglage.rc_overshoot_pct = 15;
    e->reglage.rc_buf_sz = 1000;
    e->reglage.rc_buf_initial_sz = 500;
    e->reglage.rc_buf_optimal_sz = 600;
    e->reglage.kf_mode = VPX_KF_DISABLED;
    if (!vpx_img_alloc(&e->image, VPX_IMG_FMT_I420, largeur, hauteur, 32)) goto echec;
    if (vpx_codec_enc_init(&e->codec, vpx_codec_vp8_cx(), &e->reglage, 0)) goto echec;
    vpx_codec_control(&e->codec, VP8E_SET_CPUUSED, -10);
    vpx_codec_control(&e->codec, VP8E_SET_NOISE_SENSITIVITY, 0);
    vpx_codec_control(&e->codec, VP8E_SET_STATIC_THRESHOLD, 1);
    vpx_codec_control(&e->codec, VP8E_SET_SCREEN_CONTENT_MODE, 1);
    vpx_codec_control(&e->codec, VP8E_SET_TOKEN_PARTITIONS, 2);
    vpx_codec_control(&e->codec, VP8E_SET_MAX_INTRA_BITRATE_PCT, 900);
    return e;
echec:
    vpx_img_free(&e->image);
    free(e);
    return NULL;
}

EXPORT int depano_vp8_debit(encodeur *e, int kbits) {
    e->reglage.rc_target_bitrate = kbits;
    return vpx_codec_enc_config_set(&e->codec, &e->reglage);
}

/* bgrx : 4 octets par pixel, « ligne » octets par ligne. Renvoie la taille, 0 si l'image est sautée, -1 en cas d'erreur. */
EXPORT int depano_vp8_encoder(encodeur *e, const unsigned char *bgrx, int ligne, int cle, const unsigned char **sortie) {
    int l = e->reglage.g_w, h = e->reglage.g_h;
    for (int y = 0; y < h; y += 2) {
        const unsigned char *a = bgrx + (size_t)y * ligne, *b = a + ligne;
        unsigned char *ya = e->image.planes[0] + (size_t)y * e->image.stride[0], *yb = ya + e->image.stride[0];
        unsigned char *u = e->image.planes[1] + (size_t)(y / 2) * e->image.stride[1];
        unsigned char *v = e->image.planes[2] + (size_t)(y / 2) * e->image.stride[2];
        for (int x = 0; x < l; x++) {
            ya[x] = (unsigned char)((66 * a[4 * x + 2] + 129 * a[4 * x + 1] + 25 * a[4 * x] + 4224) >> 8);
            yb[x] = (unsigned char)((66 * b[4 * x + 2] + 129 * b[4 * x + 1] + 25 * b[4 * x] + 4224) >> 8);
        }
        for (int x = 0; x < l / 2; x++) {
            int i = 8 * x;
            int bl = a[i] + a[i + 4] + b[i] + b[i + 4];
            int ve = a[i + 1] + a[i + 5] + b[i + 1] + b[i + 5];
            int ro = a[i + 2] + a[i + 6] + b[i + 2] + b[i + 6];
            u[x] = (unsigned char)((-38 * ro - 74 * ve + 112 * bl + 131584) >> 10);
            v[x] = (unsigned char)((112 * ro - 94 * ve - 18 * bl + 131584) >> 10);
        }
    }
    if (vpx_codec_encode(&e->codec, &e->image, e->instant++, 1, cle ? VPX_EFLAG_FORCE_KF : 0, VPX_DL_REALTIME)) return -1;
    vpx_codec_iter_t suite = NULL;
    const vpx_codec_cx_pkt_t *p;
    size_t total = 0;
    while ((p = vpx_codec_get_cx_data(&e->codec, &suite))) {
        if (p->kind != VPX_CODEC_CX_FRAME_PKT) continue;
        if (total + p->data.frame.sz > e->capacite) {
            size_t c = (total + p->data.frame.sz) * 2;
            unsigned char *t = realloc(e->tampon, c);
            if (!t) return -1;
            e->tampon = t;
            e->capacite = c;
        }
        memcpy(e->tampon + total, p->data.frame.buf, p->data.frame.sz);
        total += p->data.frame.sz;
    }
    *sortie = e->tampon;
    return (int)total;
}
