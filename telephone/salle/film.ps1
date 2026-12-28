# Prépare pour l'application la main calculée par animation.py. Demande ffmpeg.
#   film.ps1 <images 015.png à 081.png de ombre.py> <image finale en 1080 × 2400> <doigts seuls, même taille> <sans_telephone.png> <assets\salle>
# Chaque film porte l'image à gauche et sa transparence à droite. Les couleurs sont déjà multipliées par la transparence.
param([Parameter(Mandatory)] $Images, [Parameter(Mandatory)] $Finale, [Parameter(Mandatory)] $Doigts, [Parameter(Mandatory)] $Bureau, [Parameter(Mandatory)] $Cible)
$ErrorActionPreference = 'Stop'

function Convert-Fichier {
    & ffmpeg -v error -y @args
    if ($LASTEXITCODE -ne 0) { throw 'La conversion a échoué.' }
}

$cotes = 'format=gbrap,split[a][b];[a]premultiply=inplace=1,format=gbrp[c];[b]alphaextract,format=gray,format=gbrp[t];[c][t]hstack'
$video = 'scale=out_color_matrix=bt709:out_range=tv,format=yuv420p,setparams=color_primaries=bt709:color_trc=bt709:colorspace=bt709:range=tv'
$codage = '-an', '-c:v', 'libx264', '-preset', 'veryslow', '-crf', '19', '-bf', '0', '-map_metadata', '-1', '-movflags', '+faststart'
$entree = '-framerate', '30', '-start_number', '15', '-i', (Join-Path $Images '%03d.png')
Convert-Fichier @entree -filter_complex "$cotes,$video" @codage (Join-Path $Cible 'prendre.mp4')
Convert-Fichier @entree -filter_complex "$cotes,reverse,$video" @codage (Join-Path $Cible 'reposer.mp4')
Convert-Fichier -i $Finale -f webp "-c:v" libwebp -quality 90 (Join-Path $Cible 'main.webp')
# Les contours viennent des doigts seuls, les couleurs de l'image finale. Le bord est resserré : il y est mêlé à l'écran.
$decoupe = "[1]alphaextract,format=gray,lut=y='clip((val-110)*1.76,0,255)'[t];[0]format=rgb24[c];[c][t]alphamerge"
Convert-Fichier -i $Finale -i $Doigts -filter_complex $decoupe -f webp "-c:v" libwebp -quality 90 (Join-Path $Cible 'doigts.webp')
# Bords fondus, pour se poser sans trace sur la face avant.
$bord = "format=rgba,geq=r='r(X,Y)':g='g(X,Y)':b='b(X,Y)':a='255*min(1,min(min(X,W-1-X),min(Y,H-1-Y))/16)'"
Convert-Fichier -i $Bureau -vf $bord -f webp "-c:v" libwebp -quality 90 (Join-Path $Cible 'bureau.webp')
