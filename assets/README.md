# Game assets

Map image sources and mob texture paths can point directly to `.ase` or
`.aseprite` files. The game loads the first frame of RGB or grayscale sprites
with flat, normal image layers. It composites visible layers using their cel
and layer opacity.

Use PNG exports for maps you edit in Tiled. The Village tileset already points
to PNG exports alongside the original Aseprite files.
