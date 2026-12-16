package com.example.workmate

import androidx.compose.ui.unit.dp
import com.example.workmate.content.BRUSH_WINDOW_ID
import com.example.workmate.content.BrushToolsWindow
import com.example.workmate.content.CanvasWindow
import com.example.workmate.content.AIR_STAGE_ID
import com.example.workmate.content.AirStage
import com.example.workmate.content.HORSE_FILM_WINDOW_ID
import com.example.workmate.content.HORSE_WINDOW_ID
import com.example.workmate.content.HorseFilmWindow
import com.example.workmate.content.HorseWorkshopWindow
import com.example.workmate.content.PET_WINDOW_ID
import com.example.workmate.content.PetPickerWindow
import com.example.workmate.content.ROOM_STAGE_ID
import com.example.workmate.content.RoomHorseStage
import com.example.workmate.content.WorkMateSession
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.WorldScale

fun mainApp(scope: SpatialAppScope) = with(scope) {
    val session = WorkMateSession()

    Stage(id = AIR_STAGE_ID) {
        PicoTheme { AirStage(session) }
    }

    Stage(id = ROOM_STAGE_ID) {
        PicoTheme { RoomHorseStage(session.roomPlacement, session.pet, session.drawingPrimaryColor?.argb ?: session.brushColor) }
    }

    DefaultWindowContainer {
        PicoTheme {
            CanvasWindow(session)
        }
    }

    WindowContainer(
        id = PET_WINDOW_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 260.dp, height = 420.dp),
        worldScale = WorldScale.Dynamic,
        placement = {
            containers.firstOrNull { it.id == "WorkMateAssembly" }
                ?.let { Placement.left(it, 18.dp) }
                ?: Placement.none()
        },
    ) {
        PicoTheme { PetPickerWindow(session) }
    }

    WindowContainer(
        id = BRUSH_WINDOW_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 380.dp, height = 620.dp),
        enableMaterialBackground = false,
        worldScale = WorldScale.Dynamic,
        placement = {
            containers.firstOrNull { it.id == "WorkMateAssembly" }
                ?.let { Placement.right(it, 18.dp) }
                ?: Placement.none()
        },
    ) {
        PicoTheme {
            BrushToolsWindow(session)
        }
    }

    WindowContainer(
        id = HORSE_WINDOW_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 1180.dp, height = 820.dp),
        enableMaterialBackground = false,
        worldScale = WorldScale.Dynamic,
        // Open this result window on demand. With no left-side anchor it uses
        // the viewer's central placement instead of inheriting the old sidebar slot.
        placement = { Placement.none() },
    ) {
        PicoTheme {
            HorseWorkshopWindow(session)
        }
    }
    WindowContainer(
        id = HORSE_FILM_WINDOW_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 1040.dp, height = 690.dp),
        worldScale = WorldScale.Dynamic,
        placement = {
            containers.firstOrNull { it.id == HORSE_WINDOW_ID }
                ?.let { Placement.right(it, 24.dp) }
                ?: Placement.none()
        },
    ) {
        PicoTheme { HorseFilmWindow(session.pet) }
    }
}
