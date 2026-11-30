package pt.rogerio.serietrack;

import android.view.View;

/** Ecrã sobreposto (detalhe, pesquisa, lista…) gerido pela MainActivity. */
interface Screen {
    View view();
    void render();
}
