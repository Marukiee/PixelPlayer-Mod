#!/bin/zsh
# Makes made-up test songs with synced lyrics and a chord sheet each, for the chords on the lyrics page.
# usage: make_songs.sh OUT_DIR   (then push OUT_DIR/music to /sdcard/Music/ChordTest and OUT_DIR/chords to the app)
set -e
OUT=${1:?out dir}; mkdir -p $OUT/music $OUT/chords
# The lyrics go in the file's own LYRICS tag too: an app may not read a loose .lrc file next to it.
tone() { ffmpeg -nostdin -loglevel error -y -f lavfi -i "sine=frequency=$1:duration=75" -ac 2 -ar 44100 \
  -metadata title="$2" -metadata artist="$3" -metadata album="$4" -metadata LYRICS="$(cat "$OUT/music/$5.lrc")" "$OUT/music/$5.flac"; }

# Word by word timed (enhanced LRC).
cat > "$OUT/music/Night Signal.lrc" <<'LRC'
[00:04.00]<00:04.00>Night <00:04.60>Signal
[00:07.00]<00:07.00>Paper <00:07.40>boats <00:07.80>along <00:08.30>the <00:08.60>harbour <00:09.20>wall
[00:11.00]<00:11.00>Neon <00:11.50>fading <00:12.00>into <00:12.50>blue
[00:15.00]<00:15.00>Slow <00:15.40>down, <00:15.90>the <00:16.20>road <00:16.60>will <00:17.00>wait
[00:20.00]<00:20.00>Streetlights <00:20.80>hum <00:21.20>a <00:21.40>quiet <00:21.90>tune
[00:24.00]<00:24.00>Somewhere <00:24.70>a <00:24.90>window <00:25.50>opens <00:26.00>wide
[00:28.00]<00:28.00>Every <00:28.50>corner <00:29.10>knows <00:29.50>our <00:29.80>names
[00:32.00]<00:32.00>Every <00:32.50>corner <00:33.10>knows <00:33.50>our <00:33.80>names
LRC

# Line by line timed, one line long enough to wrap.
cat > "$OUT/music/Paper Lanterns.lrc" <<'LRC'
[00:03.00]Paper lanterns drifting over the water while the evening slowly turns to gold
[00:09.00]Hold the light a little longer
[00:13.00]Every wish we never said out loud
[00:17.00]Floats away above the crowd
[00:22.00]Paper lanterns, carry us home
[00:26.00]Paper lanterns, carry us home
LRC

# Pauses (empty timed lines) where the sheet plays only chords: an intro, a solo and an outro. With chords on the
# bubbles make room for them.
cat > "$OUT/music/Lantern Light.lrc" <<'LRC'
[00:00.00]
[00:06.00]Lantern light across the bay
[00:10.00]Waiting for the boats to stay
[00:14.00]
[00:24.00]Lantern light, show the way
[00:28.00]
LRC

tone 220 "Night Signal" "Kestrel Bay" "Harbour Lights" "Night Signal"
tone 330 "Paper Lanterns" "Odile Brandt Trio" "Blue Hour" "Paper Lanterns"
tone 294 "Lantern Light" "Odile Brandt Trio" "Blue Hour" "Lantern Light"
# A plain made-up cover on the Blue Hour songs, for places that fall back to an album cover (an artist without a photo).
ffmpeg -nostdin -loglevel error -y -f lavfi -i "color=c=0x3a6ea5:s=300x300" -frames:v 1 "$OUT/music/blue-hour.png"
for song in "Paper Lanterns" "Lantern Light"; do
  ffmpeg -nostdin -loglevel error -y -i "$OUT/music/$song.flac" -i "$OUT/music/blue-hour.png" -map 0:a -map 1 -c copy \
    -disposition:v attached_pic "$OUT/music/$song.cover.flac" && mv "$OUT/music/$song.cover.flac" "$OUT/music/$song.flac"
done
rm -f "$OUT/music/blue-hour.png"
cat > "$OUT/chords/Odile Brandt Trio, Lantern Light.cho" <<'CHO'
{title: Lantern Light}
{artist: Odile Brandt Trio}
{album: Blue Hour}
{key: G}

{comment: Intro}
[G] [C] [G] [D]

{comment: Verse}
[G]Lantern light a[C]cross the bay
[Em]Waiting for the [D]boats to stay

{comment: Solo}
[G] [C] [Em] [D] x2
[C] | [D] | [G] (x3)

{comment: Chorus}
[C]Lantern light, [D]show the [G]way

{comment: Outro}
[G] [C] [G]
CHO
# A third song without any lyrics, for the chord sheet on its own.
ffmpeg -nostdin -loglevel error -y -f lavfi -i "sine=frequency=262:duration=75" -ac 2 -ar 44100 \
  -metadata title="Harbour Waltz" -metadata artist="Kestrel Bay" -metadata album="Harbour Lights" "$OUT/music/Harbour Waltz.flac"
cat > "$OUT/chords/Kestrel Bay, Harbour Waltz.cho" <<'CHO'
{title: Harbour Waltz}
{artist: Kestrel Bay}
{key: G}

{comment: Verse}
[G]Ropes and gulls and [D]evening tide
[Em]Lanterns sway from [C]side to side

{comment: Chorus}
[C]Turn, turn, the [G]harbour waltz
[D]One more round be[G]fore it halts
CHO

cat > "$OUT/chords/Kestrel Bay, Night Signal.cho" <<'CHO'
{title: Night Signal}
{artist: Kestrel Bay}
{album: Harbour Lights}
{key: Am}

{comment: Intro}
{start_of_tab}
e|-----------------|-----------------|
B|-----1-------1---|-----1-------1---|
G|---2-------2-----|---2-------2-----|
D|-2-------2-------|-3-------3-------|
A|-----------------|-----------------|
E|-----------------|-----------------|
{end_of_tab}
[Am] [F] [C] [G]

{comment: Verse}
[Am]Night [F]Signal
[C]Paper boats along the [G]harbour wall
[Am]Neon fading [F]into blue
[C]Slow down, the [G]road will wait

{comment: Chorus}
[F]Streetlights hum a [C]quiet tune
[G]Somewhere a window [Am]opens wide
[F]Every corner [G]knows our [Am]names
CHO

cat > "$OUT/chords/Odile Brandt Trio, Paper Lanterns.cho" <<'CHO'
{title: Paper Lanterns}
{artist: Odile Brandt Trio}
{album: Blue Hour}
{key: D}
{capo: 2}

{comment: Verse}
[D]Paper lanterns drifting [A]over the water while the [Bm]evening slowly turns to [G]gold
[D]Hold the light a [A]little longer
[Bm]Every wish we never said out [G]loud
[Em]Floats away a[A7]bove the crowd

{comment: Chorus}
[G]Paper lanterns, [D]carry us [A]home
CHO
ls -R $OUT
