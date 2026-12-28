import json
import pathlib
import subprocess
import sys

from build_pack import find_audio, tables_root

HERE = pathlib.Path(__file__).parent
DEFAULT_FOLDER = "work/game"
SETTINGS = "settings.json"
NAMES = "names.txt"
INDEX = "assets.tsv"
TABLES = "tables"


class Game:
    def __init__(self, args):
        folder = pathlib.Path(args.game)
        settings = folder / SETTINGS
        stored = json.loads(settings.read_text(encoding="utf-8")) if settings.exists() else {}
        self.tool = args.asset_tool or stored.get("tool")
        self.game_dir = args.game_dir or stored.get("gameDir")
        self.gltfpack = args.gltfpack or stored.get("gltfpack")
        self.tables = pathlib.Path(args.tables or folder / TABLES)
        self.names_file = pathlib.Path(args.names or folder / NAMES)
        self.index_files = [pathlib.Path(p) for p in args.asset_index or [folder / INDEX]]
        self.audio = folder / "audio"
        self.pictures = folder / "pictures"
        for path in (self.tables, self.names_file, *self.index_files):
            if not path.exists():
                raise SystemExit(f"{path} not found. Run pipeline/prepare.py first, or point --game at the folder it wrote")
        self.table_root = tables_root(self.tables)
        self.names = set(self.names_file.read_text(encoding="utf-8").split("\n"))
        self.shared = {}
        for index in self.index_files:
            lines = index.read_text(encoding="utf-8").splitlines()
            self.shared.update(line.split("\t")[:2] for line in lines if "\t" in line)

    def bundle(self, asset):
        own = f"{asset}.ab"
        return own if own in self.names else self.shared.get(asset)

    def call_tool(self, command, *arguments):
        if not self.tool or not self.game_dir:
            raise SystemExit("The asset tool or the game folder is not set. Run pipeline/prepare.py, or pass --asset-tool and --game-dir")
        source = ["--primary", "local", "--game-dir", str(self.game_dir), "--names", str(self.names_file)]
        run([str(self.tool), command, *arguments, *source])

    def decrypt(self, bundles, folder):
        self.call_tool("decrypt", *sorted(bundles), "--deps", "--output", str(folder.resolve()))

    def extract_audio(self, sources):
        sheets = {source["sheet"].replace("\\", "/") for source in sources if source and source["sheet"]}
        done = self.audio / "extracted.txt"
        finished = set(done.read_text(encoding="utf-8").splitlines()) if done.exists() else set()
        for sheet in sorted(sheets - finished):
            print(f"  extracting {sheet}", file=sys.stderr, flush=True)
            try:
                self.call_tool("extract", sheet, "--output", str(self.audio))
            except SystemExit as error:
                print(f"  no sound from {sheet}: {error}", file=sys.stderr)
                continue
            if any(find_audio(self.audio, source) for source in sources if source and source["sheet"].replace("\\", "/") == sheet):
                finished.add(sheet)
                done.write_text("\n".join(sorted(finished)), encoding="utf-8")
        return self.audio

    def picture(self, asset):
        asset = asset.lower()
        target = self.pictures / asset
        if asset and not target.exists() and asset in self.shared:
            index = ["--asset-index", str(next(p for p in self.index_files if asset in p.read_text(encoding="utf-8")))]
            try:
                self.call_tool("extract", "--asset", asset, *index, "--output", str(self.pictures))
            except SystemExit as error:
                print(f"  no thumbnail from {asset}: {error}", file=sys.stderr)
        return target if asset and target.exists() else None


def run(command):
    try:
        result = subprocess.run(command, capture_output=True, text=True, encoding="utf-8", errors="replace")
    except FileNotFoundError:
        raise SystemExit(f"{command[0]} not found")
    if result.returncode != 0:
        raise SystemExit(f"{' '.join(command[:4])} failed\n{result.stdout[-1500:]}\n{result.stderr[-3000:]}")
    return result


def run_script(script, *arguments):
    for line in run(["uv", "run", "-q", str(HERE / script), *arguments]).stderr.splitlines():
        print(f"  {line}", file=sys.stderr)


def add_game_options(parser):
    parser.add_argument("--game", default=DEFAULT_FOLDER, help="Folder written by prepare.py")
    parser.add_argument("--asset-tool", "--pgrasset", help="Asset tool executable, instead of the one given to prepare.py")
    parser.add_argument("--game-dir", help="Installed game folder, instead of the one given to prepare.py")
    parser.add_argument("--tables", help="Extracted game tables, instead of the ones written by prepare.py")
    parser.add_argument("--names", help="Bundle name catalogue, instead of the one written by prepare.py")
    parser.add_argument("--asset-index", action="append", help="Asset index, instead of the one written by prepare.py. Repeatable")
    parser.add_argument("--gltfpack", help="gltfpack executable, instead of the one given to prepare.py")
    parser.add_argument("--texture-size", help="Largest texture edge in pixels, for devices short on memory")
    parser.add_argument("--thumb", help="Thumbnail path, with {id} in place of the id. Defaults to the picture in the game")
    parser.add_argument("--no-audio", action="store_true", help="Leave out music and voice lines")
    parser.add_argument("--list", action="store_true", help="Only list what can be built")
    parser.add_argument("--output", default="work/packs", help="Folder for the finished packs")


def pack_options(game, args, item, picture):
    options = ["--tables", str(game.tables), "--output", args.output, "--compress-textures"]
    thumb = args.thumb.format(id=item) if args.thumb else game.picture(picture)
    for name, value in (("gltfpack", game.gltfpack), ("texture-size", args.texture_size), ("thumb", thumb)):
        if value:
            options += [f"--{name}", str(value)]
    return options


def report(output, name):
    pack = pathlib.Path(output) / name
    print(f"  {pack} ({pack.stat().st_size / 1e6:.0f} MB)", flush=True)
