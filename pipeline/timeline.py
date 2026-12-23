import sys
import zlib

import numpy as np

from clips import ClipSampler

STATE_TIMELINES = ("FullTimeLine", "ChargeTimeLine")
ROUND_TRIP_TIMELINE = "AnimEnableGyro"
GAME_OBJECT_CLASS = 1
TRANSFORM_CLASS = 4
TRANSFORM_DIMENSIONS = {1: 3, 2: 4, 3: 3, 4: 3}
ACTIVE_ATTRIBUTE = zlib.crc32(b"m_IsActive")
PROPERTY_BITS = 0x0FFFFFFF


def key_of(reader):
    return reader.assets_file.name, reader.path_id


def components(game_object):
    return [entry.component.deref() for entry in game_object.m_Component]


def transform_of(game_object):
    return next(c for c in components(game_object) if c.type.name in ("Transform", "RectTransform")).read()


def children(game_object):
    return [child.deref().read().m_GameObject.deref() for child in transform_of(game_object).m_Children]


def descendant(game_object, path):
    for name in path.split("/") if path else ():
        found = next((c for c in children(game_object.read()) if c.read().m_Name == name), None)
        if found is None:
            return None
        game_object = found
    return game_object


def paths(game_object, prefix=""):
    yield prefix, game_object
    for child in children(game_object.read()):
        name = child.read().m_Name
        yield from paths(child, f"{prefix}/{name}" if prefix else name)


def owner(reader):
    return reader if reader.type.name == "GameObject" else reader.read().m_GameObject.deref()


def material_values(renderer):
    values = {}
    for pointer in renderer.read().m_Materials:
        saved = pointer.deref().read().m_SavedProperties
        values.update({name: float(value) for name, value in saved.m_Floats})
        values.update({name: [c.r, c.g, c.b, c.a] for name, c in saved.m_Colors})
    return values


class StateTimelines:
    def __init__(self, root):
        self.renderers = {}
        self.activity = {}
        folder = descendant(root, "Animations")
        directors = [descendant(folder, name) if folder else None for name in STATE_TIMELINES]
        round_trip = descendant(folder, ROUND_TRIP_TIMELINE) if folder else None
        if None not in directors:
            for state, director in enumerate(directors):
                self.read_director(self.player(director), state)
        elif round_trip:
            player = self.player(round_trip)
            moments = self.steady_moments(player)
            for state, moment in enumerate(moments):
                self.read_director(player, state, moment)
        else:
            return
        self.renderers = {key: self.complete(*entry) for key, entry in self.renderers.items()}

    @staticmethod
    def player(director):
        found = next(c for c in components(director.read()) if c.type.name == "PlayableDirector")
        return found.read_typetree(wrap=True)

    @staticmethod
    def steady_moments(director):
        for track in director.m_PlayableAsset.deref().read_typetree(wrap=True).m_Tracks:
            clips = track.deref().read_typetree(wrap=True).m_Clips
            events = [getattr(clip.m_Asset.deref().read_typetree(wrap=True), "EventInfo", None) for clip in clips]
            if [getattr(event, "GIIndex", None) for event in events] == [0, 1, 0]:
                return 0.0, (clips[0].m_Start + clips[0].m_Duration + clips[2].m_Start) / 2
        return ()

    def read_director(self, director, state, moment=None):
        bindings = {key_of(b.key.deref()): b.value for b in director.m_SceneBindings if b.key and b.value}
        references = {name: pointer for name, pointer in director.m_ExposedReferences.m_References}
        if not director.m_PlayableAsset:
            return
        asset = director.m_PlayableAsset.deref().read_typetree(wrap=True)
        for track in asset.m_Tracks:
            self.read_track(track.deref(), bindings, references, state, moment)

    def read_track(self, reader, bindings, references, state, moment):
        track = reader.read_typetree(wrap=True)
        target = bindings.get(key_of(reader))
        clips = [(getattr(track, "m_InfiniteClip", None), moment)]
        entries = track.m_Clips
        if moment is not None:
            entries = [e for e in entries if e.m_Start <= max(moment, entries[0].m_Start) < e.m_Start + e.m_Duration]
        for entry in entries:
            playable = entry.m_Asset.deref().read_typetree(wrap=True)
            time = None if moment is None else max(moment - entry.m_Start, 0.0) * entry.m_TimeScale + entry.m_ClipIn
            clips.append((getattr(playable, "m_Clip", None), time))
            source = getattr(playable, "sourceGameObject", None)
            pointer = references.get(source.exposedName) if source else None
            if pointer:
                self.activity.setdefault(key_of(pointer.deref()), {})[state] = True
        if target:
            for clip, time in clips:
                if clip:
                    self.read_clip(clip.deref().read(), owner(target.deref()), state, time)
        for child in track.m_Children:
            self.read_track(child.deref(), bindings, references, state, moment)

    def read_clip(self, clip, root, state, time):
        objects = {zlib.crc32(path.encode("utf-8")) if path else 0: game_object for path, game_object in paths(root)}
        sampler = ClipSampler(clip)
        stop = float(clip.m_MuscleClip.m_StopTime)
        end = np.array([stop if time is None else min(time, stop)])
        curve = 0
        for binding in clip.m_ClipBindingConstant.genericBindings:
            index = curve
            curve += TRANSFORM_DIMENSIONS.get(binding.attribute, 1) if binding.typeID == TRANSFORM_CLASS else 1
            game_object = objects.get(binding.path)
            if game_object is None or index >= sampler.total:
                continue
            value = float(sampler.sample(index, end)[0])
            if binding.typeID == GAME_OBJECT_CLASS and binding.attribute == ACTIVE_ATTRIBUTE:
                self.activity.setdefault(key_of(game_object), {}).setdefault(state, value > 0.5)
            elif binding.typeID != TRANSFORM_CLASS:
                renderer = next((c for c in components(game_object.read()) if c.type.name.endswith("Renderer")), None)
                if renderer is not None:
                    _, values = self.renderers.setdefault(key_of(renderer), (renderer, ({}, {})))
                    values[state][binding.attribute & PROPERTY_BITS, binding.attribute >> 28] = value

    def complete(self, renderer, states):
        defaults = material_values(renderer)
        names = {zlib.crc32(name.encode("utf-8")) & PROPERTY_BITS: name for name in defaults}
        result = {}
        for prop in sorted({key[0] for values in states for key in values}):
            name = names.get(prop)
            if name is None:
                print(f"timeline property {prop:#x} is not on its material", file=sys.stderr)
                continue
            result[name] = [self.value(defaults[name], prop, values) for values in states]
        return result

    @staticmethod
    def value(default, prop, values):
        if isinstance(default, float):
            return next((v for (key, _), v in values.items() if key == prop), default)
        return [values.get((prop, 4 + channel), default[channel]) for channel in range(4)]
