"""Command-line preview for validating a camera or video source."""

from __future__ import annotations

import argparse
import logging
import time
from pathlib import Path

import cv2

from dms.camera.source import SourceValue, VideoSource, VideoSourceError

LOGGER = logging.getLogger(__name__)
WINDOW_NAME = "DMS Phase 1 - Video Preview"


def build_parser() -> argparse.ArgumentParser:
    """Create the command-line interface for the preview utility."""
    parser = argparse.ArgumentParser(description="Preview a camera or video file for the DMS.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--camera-index", type=int, help="Open this camera index, usually 0.")
    group.add_argument("--video", type=Path, help="Open this video file.")
    parser.add_argument("--width", type=int, help="Requested camera frame width.")
    parser.add_argument("--height", type=int, help="Requested camera frame height.")
    parser.add_argument("--no-display", action="store_true", help="Read frames without a preview window.")
    parser.add_argument("--max-frames", type=int, help="Stop after this many frames.")
    return parser


def run_preview(source: SourceValue, *, width: int | None = None, height: int | None = None,
                display: bool = True, max_frames: int | None = None) -> int:
    """Read a source, optionally display it, and return the frame count."""
    if max_frames is not None and max_frames < 1:
        raise ValueError("max_frames must be at least 1 when supplied.")
    frame_count = 0
    started_at = time.perf_counter()
    with VideoSource(source, width=width, height=height) as video_source:
        while max_frames is None or frame_count < max_frames:
            try:
                frame = video_source.read()
            except VideoSourceError:
                if frame_count == 0:
                    raise
                LOGGER.info("Video source ended after %s frames.", frame_count)
                break
            frame_count += 1
            if display:
                fps = frame_count / max(time.perf_counter() - started_at, 1e-6)
                cv2.putText(frame, f"FPS: {fps:.1f}", (16, 32), cv2.FONT_HERSHEY_SIMPLEX,
                            0.8, (0, 255, 0), 2, cv2.LINE_AA)
                cv2.imshow(WINDOW_NAME, frame)
                if cv2.waitKey(1) & 0xFF in (ord("q"), 27):
                    break
    if display:
        cv2.destroyAllWindows()
    LOGGER.info("Read %s frame(s).", frame_count)
    return frame_count


def main() -> int:
    """Parse CLI arguments and run the preview."""
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    args = build_parser().parse_args()
    source: SourceValue = args.video if args.video is not None else args.camera_index
    try:
        run_preview(source, width=args.width, height=args.height,
                    display=not args.no_display, max_frames=args.max_frames)
    except (VideoSourceError, ValueError) as error:
        LOGGER.error("Camera/video check failed: %s", error)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
