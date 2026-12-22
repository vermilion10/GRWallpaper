import struct

import numpy as np


class StreamedCurves:
    def __init__(self, words, curve_count):
        raw = np.asarray(words, dtype=np.uint32).tobytes()
        keys = [[] for _ in range(curve_count)]
        offset = 0
        while offset + 8 <= len(raw):
            time, count = struct.unpack_from("<fi", raw, offset)
            offset += 8
            for _ in range(count):
                index, c0, c1, c2, c3 = struct.unpack_from("<i4f", raw, offset)
                offset += 20
                if 0 <= index < curve_count:
                    keys[index].append((time, c0, c1, c2, c3))
        self.curves = []
        for curve in keys:
            curve.sort(key=lambda k: k[0])
            self.curves.append(np.asarray(curve, dtype=np.float64).reshape(-1, 5))

    def sample(self, index, times):
        curve = self.curves[index]
        if curve.shape[0] == 0:
            return np.zeros_like(times)
        positions = np.searchsorted(curve[:, 0], times, side="right") - 1
        positions = np.clip(positions, 0, curve.shape[0] - 1)
        key = curve[positions]
        dt = np.where(np.isfinite(key[:, 0]), times - key[:, 0], 0.0)
        dt = np.maximum(dt, 0.0)
        return ((key[:, 1] * dt + key[:, 2]) * dt + key[:, 3]) * dt + key[:, 4]


class ClipSampler:
    def __init__(self, clip):
        data = clip.m_MuscleClip.m_Clip.data
        self.streamed_count = int(data.m_StreamedClip.curveCount)
        self.streamed = StreamedCurves(data.m_StreamedClip.data, self.streamed_count)
        self.dense = data.m_DenseClip
        self.dense_count = int(self.dense.m_CurveCount)
        self.dense_samples = np.asarray(self.dense.m_SampleArray, dtype=np.float64)
        if self.dense_count and self.dense.m_FrameCount:
            self.dense_samples = self.dense_samples.reshape(int(self.dense.m_FrameCount), self.dense_count)
        constant = data.m_ConstantClip.data if data.m_ConstantClip is not None else []
        self.constant = np.asarray(constant, dtype=np.float64)
        self.total = self.streamed_count + self.dense_count + len(self.constant)

    def sample(self, index, times):
        if index < self.streamed_count:
            return self.streamed.sample(index, times)
        index -= self.streamed_count
        if index < self.dense_count:
            frames = (times - self.dense.m_BeginTime) * self.dense.m_SampleRate
            frames = np.clip(frames, 0, self.dense_samples.shape[0] - 1)
            low = np.floor(frames).astype(int)
            high = np.minimum(low + 1, self.dense_samples.shape[0] - 1)
            blend = frames - low
            column = self.dense_samples[:, index]
            return column[low] * (1 - blend) + column[high] * blend
        index -= self.dense_count
        return np.full_like(times, self.constant[index])
