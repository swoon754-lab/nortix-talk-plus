package com.mnm.app;
import android.content.Context;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import androidx.appcompat.widget.AppCompatEditText;
/** EditText that asks the keyboard for incognito mode (no personalised learning, no suggestions) when the privacy option is on. */
public class IncogEdit extends AppCompatEditText {
  public IncogEdit(Context c){ super(c); }
  @Override public InputConnection onCreateInputConnection(EditorInfo o){
    InputConnection ic=super.onCreateInputConnection(o);
    try{
      if(Store.p!=null&&Store.b("incog",false)){
        o.imeOptions|=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        if((o.inputType&InputType.TYPE_MASK_CLASS)==InputType.TYPE_CLASS_TEXT) o.inputType|=InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
      }
    }catch(Exception e){}
    return ic; }
}
